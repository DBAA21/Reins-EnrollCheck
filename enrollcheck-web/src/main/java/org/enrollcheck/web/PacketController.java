package org.enrollcheck.web;

import com.fasterxml.jackson.core.type.TypeReference;
import java.io.IOException;
import java.security.Principal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.enrollcheck.core.util.Json;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** The packet endpoints of SPEC section 4 that M1 needs: upload (starts a review), list and report. */
@RestController
@RequestMapping("/api/packets")
public class PacketController {

  private final PacketService packets;
  private final PacketRepository store;
  private final ReviewService reviews;
  private final PacketProgress progress;
  private final ApprovalController approvals;

  private final KnowledgeRepository knowledge;
  private final RequirementRepository requirements;

  public PacketController(PacketService packets, PacketRepository store, ReviewService reviews, PacketProgress progress,
      ApprovalController approvals, KnowledgeRepository knowledge, RequirementRepository requirements) {
    this.knowledge = knowledge;
    this.requirements = requirements;
    this.packets = packets;
    this.store = store;
    this.reviews = reviews;
    this.progress = progress;
    this.approvals = approvals;
  }

  public record Created(String packetId) {}

  /**
   * Multipart: {@code pluginId}, {@code applicant} (JSON object of field id to value), optional
   * {@code documentTypes} (JSON object of file name to document type id) and one or more {@code files}.
   */
  @PostMapping(consumes = "multipart/form-data")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Created create(@RequestParam(name = "pluginId", required = false) String pluginId,
      @RequestParam(name = "applicant", required = false) String applicant,
      @RequestParam(name = "documentTypes", required = false) String documentTypes,
      @RequestParam(name = "files", required = false) List<MultipartFile> files, Principal principal)
      throws IOException {
    var orgId = CurrentOrg.of(principal);
    List<PacketService.Upload> uploads = new ArrayList<>();
    for (MultipartFile f : files == null ? List.<MultipartFile>of() : files) {
      uploads.add(new PacketService.Upload(f.getOriginalFilename(), f.getBytes()));
    }
    var created = packets.create(orgId, pluginId, jsonMap(applicant, "applicant"), jsonMap(documentTypes, "documentTypes"),
        uploads);
    return new Created(created.packetId());
  }

  /** FR-26: a new review of the same packet; answers the new packet's id. */
  @PostMapping("/{packetId}/rerun")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Created rerun(@PathVariable("packetId") String packetId, Principal principal) {
    return new Created(packets.rerun(CurrentOrg.of(principal), packetId).packetId());
  }

  @GetMapping
  public List<ApiViews.PacketSummary> list(Principal principal) {
    var orgId = CurrentOrg.of(principal);
    return store.packets(orgId).stream()
        .map(s -> ApiViews.summary(s, ApiViews.notDismissed(store.report(orgId, s.packetId()).map(r -> r.findings())
            .orElse(store.interim(orgId, s.packetId())), store.annotations(orgId, s.packetId())),
            reviews.registry().find(s.pluginId())))
        .toList();
  }

  @GetMapping("/{packetId}")
  public ApiViews.PacketView get(@PathVariable("packetId") String packetId, Principal principal) {
    var orgId = CurrentOrg.of(principal);
    var s = store.find(orgId, packetId).orElseThrow(() -> new NotFoundException("There is no packet " + packetId + "."));
    // KL-04: with the organization requirements the review ran with, so an added one has its name, row and rules.
    var plugin = requirements.viewPlugin(orgId, s)
        .orElseThrow(() -> new NotFoundException("The checklist of packet " + packetId + " is no longer installed."));
    // Review finding 7: actions as their stored requests show them now, not the report's frozen copy.
    return ApiViews.packet(s, store.report(orgId, packetId), plugin, reviews.settings().approvalTiming().maxReminders(),
        progress.phase(packetId), List.of(), store.interim(orgId, packetId),
        store.annotations(orgId, packetId), store.decisions(orgId, packetId), store.sensitive(orgId, packetId, plugin),
        knowledge.citations(orgId, plugin.id()), approvals.stored(orgId, s, plugin));
  }

  /**
   * UI-04: live progress as server-sent events. Each message is {@code event: phase} with {@code {"phase": ...}}
   * (READING, LOOKING_UP, CHECKING, DOUBLE_CHECKING, PREPARING, DONE, FAILED); the stream ends after DONE or FAILED.
   */
  @GetMapping(path = "/{packetId}/events", produces = "text/event-stream")
  public SseEmitter events(@PathVariable("packetId") String packetId, Principal principal) {
    // TI-05: only a packet of the signed-in user's organization can be followed.
    var s = store.find(CurrentOrg.of(principal), packetId).orElseThrow(() -> new NotFoundException("There is no packet " + packetId + "."));
    return progress.follow(packetId, ApiViews.phase(s.status()));
  }

  private static Map<String, String> jsonMap(String json, String name) {
    if (json == null || json.isBlank()) {
      return Map.of();
    }
    try {
      return Json.mapper().readValue(json, new TypeReference<Map<String, String>>() {});
    } catch (IOException e) {
      throw new UploadException("The " + name + " part of the upload is not a JSON object of text values.");
    }
  }
}
