package org.enrollcheck.web;

import java.time.Clock;
import org.enrollcheck.core.files.LocalFileStore;
import org.enrollcheck.core.store.InMemoryPacketData;
import org.enrollcheck.core.store.OrgId;

/** For tests that build the web services by hand: one organization, in-memory stores, files under the test folder. */
final class TestRepos {

  /** The organization these tests' packets belong to. */
  static final OrgId ORG = OrgId.of("00000000-0000-0000-0000-0000000000aa");

  private TestRepos() {}

  static PacketRepository repository(WebSettings web, InMemoryPacketData data) {
    return new PacketRepository(data, data, data, new LocalFileStore(web.dataDir()), Clock.systemUTC());
  }
}
