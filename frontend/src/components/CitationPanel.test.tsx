import { renderToStaticMarkup } from "react-dom/server";
import { describe, expect, it } from "vitest";
import type { Passage as PassageData } from "@/api/types";
import { Passage } from "./CitationPanel";

const passage: PassageData = {
  chunkId: "rules#2",
  sectionLabel: "Rules 2",
  source: "rules",
  paragraphs: Array.from({ length: 12 }, (_, i) => (i === 7 ? "The intake form is signed before the first day." : `General paragraph ${i}.`)),
  whyApplies: "This is the rule behind the requirement.",
  scope: "SHARED",
};
const render = (whole: boolean) =>
  renderToStaticMarkup(<Passage passage={passage} topic="Signed intake form on file" policy={false} whole={whole} onToggle={() => {}} />);

// Demo polish P4: the panel opens on a readable excerpt, with the whole section one press away.
describe("regulation side panel", () => {
  it("shows the relevant paragraphs and a toggle, not the whole section", () => {
    const html = render(false);
    expect(html).toContain("The intake form is signed before the first day.");
    expect(html).toContain("General paragraph 6.");
    expect(html).not.toContain("General paragraph 0.");
    expect(html).toContain("Show the whole section (12 paragraphs)");
    expect(html).toContain('aria-expanded="false"');
  });

  it("shows every paragraph once expanded", () => {
    const html = render(true);
    for (let i = 0; i < 12; i++) if (i !== 7) expect(html).toContain(`General paragraph ${i}.`);
    expect(html).toContain("Show less");
    expect(html).toContain('aria-expanded="true"');
  });

  it("has no toggle for a short section", () => {
    const html = renderToStaticMarkup(
      <Passage passage={{ ...passage, paragraphs: ["One.", "Two."] }} topic="x" policy={false} whole={false} onToggle={() => {}} />,
    );
    expect(html).not.toContain("Show the whole section");
  });
});
