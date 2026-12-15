import { Injectable, computed, signal } from "@angular/core";
import type { Definition } from "./main";

export const sections = [
  { key: "agents", kind: "agent", title: "Agents", icon: "Boxes" },
  { key: "prompts", kind: "prompt", title: "Prompts", icon: "FileText" },
  { key: "skills", kind: "skill", title: "Skills", icon: "Layers" },
  {
    key: "brouillons",
    kind: "draft",
    title: "Mes brouillons",
    icon: "FilePenLine",
  },
] as const;
export type Section = (typeof sections)[number]["key"];
export const panels = [
  { key: "apercu", title: "Prompt complet", icon: "ScanText" },
  { key: "instructions", title: "Instructions", icon: "SlidersHorizontal" },
  { key: "format", title: "Format JSON", icon: "Braces" },
  { key: "prompts", title: "Prompts associés", icon: "FileText" },
  { key: "skills", title: "Skills", icon: "Layers" },
  { key: "delegations", title: "Agents délégués", icon: "Network" },
] as const;
export type Panel = (typeof panels)[number]["key"];
export interface Position {
  panel: Panel;
  focus: string;
}
type ReturnTo = { hash: string; name: string };

function readPage() {
  const [key, id = "", tab, focus = ""] = location.hash.slice(1).split("/");
  const section = sections.find((s) => s.key === key) ?? sections[0];
  const panel =
    panels.find((p) => p.key === tab)?.key ??
    (key === "brouillons" ? "instructions" : "apercu");
  return {
    section,
    id,
    panel,
    focus,
    origin: history.state?.studioOrigin as ReturnTo | undefined,
  };
}

@Injectable({ providedIn: "root" })
export class Navigation {
  readonly page = signal(readPage());
  readonly editing = computed(() => this.page().section.kind === "draft");
  constructor() {
    window.addEventListener("popstate", () => this.page.set(readPage()));
    window.addEventListener("hashchange", () => this.page.set(readPage()));
  }
  private go(hash: string, origin?: ReturnTo) {
    if (location.hash === hash) return;
    history.pushState({ studioOrigin: origin }, "", hash);
    this.page.set(readPage());
    window.scrollTo(0, 0);
  }
  list(key: Section) {
    this.go("#" + key);
  }
  open(item: Definition, edit = false, position?: Position, from?: Definition) {
    const section = edit
      ? "brouillons"
      : sections.find((s) => s.kind === item.kind)!.key;
    const origin = from ? { hash: location.hash, name: from.name } : undefined;
    const suffix = position
      ? "/" + position.panel + (position.focus ? "/" + position.focus : "")
      : "";
    this.go("#" + section + "/" + item.id + suffix, origin);
  }
  panel(panel: Panel, focus = "") {
    const page = this.page();
    this.go(
      "#" +
        page.section.key +
        "/" +
        page.id +
        "/" +
        panel +
        (focus ? "/" + focus : ""),
      page.origin,
    );
  }
  back() {
    const parent = this.page().origin;
    if (parent?.hash.startsWith("#")) this.go(parent.hash);
    else this.list(this.page().section.key);
  }
}
