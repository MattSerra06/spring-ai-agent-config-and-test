import { Component, computed, effect, inject, signal } from "@angular/core";
import { bootstrapApplication } from "@angular/platform-browser";
import { Icon } from "./icon";
import { AgentChat } from "./agent-chat";
import { Inspector } from "./inspector";
import { Drafts, validDraft } from "./drafts";
import { Navigation, sections, type Section } from "./navigation";

export interface Definition {
  id: string;
  kind: string;
  name: string;
  icon: string;
  description: string;
  mode: string;
  model: string;
  content: string;
  skills: string[];
  prompts: string[];
  delegates: string[];
  inputSchema?: Record<string, unknown>;
  outputSchema?: Record<string, unknown>;
  scenarios?: { name: string; input: unknown; expected?: unknown }[];
}
export interface Catalog {
  revision: string;
  items: Record<string, Definition>;
}

@Component({
  selector: "studio-root",
  imports: [Icon, AgentChat, Inspector],
  templateUrl: "./catalog.html",
})
export class Studio {
  readonly nav = inject(Navigation);
  readonly drafts = inject(Drafts);
  readonly sections = sections;
  readonly section = computed(() => this.nav.page().section);
  readonly catalog = signal<Catalog | null>(null);
  readonly selected = computed(() => {
    const { section, id } = this.nav.page();
    const item = this.catalog()?.items[id];
    return item?.kind === (section.kind === "draft" ? "agent" : section.kind)
      ? item
      : undefined;
  });
  readonly search = signal("");
  readonly list = signal(false);
  readonly error = signal(false);
  readonly loading = signal(false);
  readonly validDraft = validDraft;
  readonly entries = computed(() => {
    const items = Object.values(this.catalog()?.items ?? {});
    if (this.nav.editing()) {
      const drafts = this.drafts.records();
      return items
        .filter((x) => drafts.has(x.id))
        .sort((a, b) => drafts.get(b.id)!.updated - drafts.get(a.id)!.updated);
    }
    return items
      .filter((x) => x.kind === this.section().kind)
      .sort((a, b) =>
        a.id === "platform.default"
          ? -1
          : b.id === "platform.default"
            ? 1
            : a.name.localeCompare(b.name, "fr"),
      );
  });
  readonly visible = computed(() => {
    const query = this.search().toLowerCase().trim();
    return this.entries().filter((x) =>
      [x.name, x.id, x.description].join(" ").toLowerCase().includes(query),
    );
  });
  constructor() {
    effect(() => {
      this.section();
      this.search.set("");
    });
    effect(() => {
      document.title = [
        this.selected()?.name,
        this.section().title,
        "Agent Studio",
      ]
        .filter(Boolean)
        .join(" · ");
    });
    void this.load();
  }
  browse(section: Section) {
    this.search.set("");
    this.nav.list(section);
  }
  date(timestamp: number) {
    return timestamp
      ? new Intl.DateTimeFormat("fr-FR", {
          day: "numeric",
          month: "short",
          hour: "2-digit",
          minute: "2-digit",
        }).format(timestamp)
      : "Enregistré localement";
  }
  countUses(id: string) {
    return Object.values(this.catalog()?.items ?? {}).filter(
      (x) =>
        x.kind === "agent" && (x.prompts.includes(id) || x.skills.includes(id)),
    ).length;
  }
  async load() {
    this.loading.set(true);
    try {
      const r = await fetch("/admin/v1/catalog", { cache: "no-store" });
      if (!r.ok) throw Error();
      const catalog = await r.json();
      this.catalog.set(catalog);
      this.drafts.load(catalog);
      this.error.set(false);
    } catch {
      this.error.set(true);
    } finally {
      this.loading.set(false);
    }
  }
}
bootstrapApplication(Studio).catch(console.error);
