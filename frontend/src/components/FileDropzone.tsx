import { useId, useRef, useState } from "react";
import { Upload } from "lucide-react";
import type { DocumentType } from "@/api/types";
import { Button } from "@/components/ui/button";
import { fileSize, plural } from "@/lib/format";
import { cn } from "@/lib/utils";

// DESIGN.md file-dropzone (UI-02, UI-03). A native <input type="file"> behind one large button: no extra
// dependency, and the browser's own file dialog keeps keyboard and screen-reader support.
export interface PickedFile {
  file: File;
  typeId: string;
}

export function FileDropzone({
  accept,
  maxBytes,
  documentTypes,
  listLabel = "Files to review",
  files,
  onChange,
  invalid,
  describedBy,
}: {
  accept: string[];
  maxBytes: number;
  /** UI-03 document types; leave out for uploads that have none (Knowledge). */
  documentTypes?: DocumentType[];
  /** The accessible name of the picked-files list. */
  listLabel?: string;
  files: PickedFile[];
  onChange: (files: PickedFile[]) => void;
  invalid?: boolean;
  describedBy?: string;
}) {
  const input = useRef<HTMLInputElement>(null);
  const hintId = useId();
  const [dragging, setDragging] = useState(false);
  const [refused, setRefused] = useState<string[]>([]);
  const [announce, setAnnounce] = useState("");

  function add(list: FileList | null) {
    if (!list) return;
    const ok: PickedFile[] = [];
    const bad: string[] = [];
    for (const file of Array.from(list)) {
      const ext = file.name.includes(".") ? file.name.slice(file.name.lastIndexOf(".")).toLowerCase() : "";
      if (!accept.includes(ext)) bad.push(`${file.name} can't be used. Use ${accept.map((a) => a.slice(1).toUpperCase()).join(", ")}.`);
      else if (file.size > maxBytes) bad.push(`${file.name} is too large. The limit is ${fileSize(maxBytes)}.`);
      else if (!files.some((f) => f.file.name === file.name)) ok.push({ file, typeId: "" });
    }
    setRefused(bad);
    if (ok.length) onChange([...files, ...ok]);
    setAnnounce(`${plural(ok.length, "file")} added${bad.length ? `, ${bad.length} refused` : ""}.`);
  }

  return (
    <div className="grid gap-md">
      <button
        type="button"
        aria-describedby={[hintId, describedBy].filter(Boolean).join(" ")}
        aria-invalid={invalid || undefined}
        onClick={() => input.current?.click()}
        onDragOver={(e) => {
          e.preventDefault();
          setDragging(true);
        }}
        onDragLeave={() => setDragging(false)}
        onDrop={(e) => {
          e.preventDefault();
          setDragging(false);
          add(e.dataTransfer.files);
        }}
        className={cn(
          "grid min-h-[200px] w-full cursor-pointer justify-items-center content-center gap-sm rounded-lg border-2 border-dashed border-border-control px-xl py-xxl text-center",
          dragging ? "bg-surface-selected" : "bg-surface hover:bg-surface-hover",
          invalid && "border-danger-fg",
        )}
      >
        <Upload className="size-10 text-ink-muted" aria-hidden="true" />
        <span className="text-body-medium">Drag files here, or choose files</span>
        <span id={hintId} className="text-body-sm text-ink-muted">
          {accept.map((a) => a.slice(1).toUpperCase()).join(", ")}. Up to {fileSize(maxBytes)} each.
        </span>
      </button>
      <input
        ref={input}
        type="file"
        multiple
        accept={accept.join(",")}
        className="sr-only"
        tabIndex={-1}
        aria-hidden="true"
        onChange={(e) => {
          add(e.target.files);
          e.target.value = "";
        }}
      />
      <p aria-live="polite" className="sr-only">{announce}</p>
      {refused.length > 0 && (
        <ul className="grid gap-xxs text-body-sm text-danger-fg">
          {refused.map((r) => (
            <li key={r}>{r}</li>
          ))}
        </ul>
      )}
      {files.length > 0 && (
        <ul className="overflow-hidden rounded-lg border border-hairline" aria-label={listLabel}>
          {files.map((f, i) => (
            <li key={f.file.name} className="flex flex-wrap items-center gap-sm border-b border-hairline px-lg py-sm last:border-b-0">
              <span className="min-w-0 flex-1 break-all">
                {f.file.name} <span className="text-body-sm text-ink-muted">({fileSize(f.file.size)})</span>
              </span>
              {documentTypes && (<>
              <label className="sr-only" htmlFor={`type-${i}`}>
                Document type for {f.file.name}
              </label>
              <select
                id={`type-${i}`}
                value={f.typeId}
                onChange={(e) => onChange(files.map((x, j) => (j === i ? { ...x, typeId: e.target.value } : x)))}
                className="min-h-11 rounded-md border border-border-control bg-canvas px-[14px] text-body"
              >
                <option value="">Let the review decide</option>
                {documentTypes.map((t) => (
                  <option key={t.id} value={t.id}>
                    {t.label}
                  </option>
                ))}
              </select>
              </>)}
              <Button variant="ghost" type="button" onClick={() => onChange(files.filter((_, j) => j !== i))}>
                Remove<span className="sr-only"> {f.file.name}</span>
              </Button>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
