import {
  ChangeDetectorRef,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
  ElementRef,
  viewChild,
} from "@angular/core";
import { Icon } from "./icon";
import { NgTemplateOutlet } from "@angular/common";
import { JsonFormat } from "./json-format";
import type { Catalog, Definition } from "./main";
import { Drafts, validDraft, validSchemas } from "./drafts";
import { Navigation, panels, type Panel } from "./navigation";
import {
  configuration,
  fromPublished,
  resource,
  type Config,
  type Draft,
  type Group,
  type Resource,
} from "./playground";

@Component({
  selector: "studio-inspector",
  imports: [Icon, NgTemplateOutlet, JsonFormat],
  templateUrl: "./inspector.html",
  styleUrl: "./inspector.css",
})
export class Inspector {
  readonly catalog = input.required<Catalog>();
  readonly item = input.required<Definition>();
  readonly launch = output<{ agent: Definition; draft?: Draft }>();
  readonly drafts = inject(Drafts);
  readonly nav = inject(Navigation);
  private readonly changeDetector = inject(ChangeDetectorRef);
  readonly panels = computed(() =>
    panels.filter((p) => p.key !== "format" || this.item().mode === "json"),
  );
  readonly validSchemas = validSchemas;
  readonly groups: Group[] = ["prompts", "skills"];
  readonly delegateNames = computed(() =>
    this.current()
      .delegates.map((id) => this.catalog().items[id].name)
      .join(", "),
  );
  readonly editing = this.nav.editing;
  readonly panel = computed(
    () =>
      this.panels().find((p) => p.key === this.nav.page().panel)?.key ??
      "apercu",
  );
  readonly saved = computed(() => this.drafts.records().get(this.item().id));
  readonly published = computed(() =>
    fromPublished(this.catalog(), this.item()),
  );
  readonly current = computed(() =>
    this.editing()
      ? (this.saved()?.draft ?? this.published())
      : this.published(),
  );
  readonly group = computed<Group>(() =>
    this.panel() === "skills" ? "skills" : "prompts",
  );
  readonly active = computed(() => {
    const items = this.current()[this.group()];
    return items.find((r) => r.id === this.nav.page().focus) ?? items[0];
  });
  readonly valid = computed(() => validDraft(this.current()));
  readonly config = signal<Config | null>(null);
  readonly message = signal("");
  readonly copied = signal("");
  readonly available = computed(() =>
    Object.values(this.catalog().items).sort((a, b) =>
      a.name.localeCompare(b.name, "fr"),
    ),
  );
  readonly callers = computed(() =>
    this.available().filter((x) => x.delegates.includes(this.item().id)),
  );
  readonly candidates = computed(() => {
    const root = this.item().id;
    const allowed = (id: string, seen: Set<string>): boolean => {
      if (id === root) return false;
      if (seen.has(id)) return true;
      seen.add(id);
      return this.catalog().items[id].delegates.every((next) =>
        allowed(next, seen),
      );
    };
    return this.available()
      .filter(
        (x) =>
          x.kind === "agent" &&
          x.id !== root &&
          !this.current().delegates.includes(x.id),
      )
      .map((x) => ({ ...x, allowed: allowed(x.id, new Set()) }));
  });
  addDelegate(id: string) {
    if (this.candidates().some((x) => x.id === id && x.allowed))
      this.patch({ delegates: [...this.current().delegates, id] });
  }
  removeDelegate(id: string) {
    this.patch({ delegates: this.current().delegates.filter((x) => x !== id) });
  }
  movePrompt(index: number, delta: number) {
    const prompts = [...this.current().prompts];
    if (!this.editing() || !prompts[index] || !prompts[index + delta]) return;
    const selected = this.active()?.id;
    prompts.splice(index + delta, 0, ...prompts.splice(index, 1));
    this.patch({ prompts });
    if (this.panel() === "prompts" && selected)
      this.nav.panel("prompts", selected);
  }
  readonly options = computed(() =>
    this.available().filter(
      (x) =>
        x.kind + "s" === this.group() &&
        !this.current()[this.group()].some((v) => v.id === x.id),
    ),
  );
  readonly model = computed(
    () =>
      this.config()?.models?.[this.current().model] ??
      this.config()?.model ??
      this.current().model,
  );
  private readonly title = viewChild<ElementRef<HTMLElement>>("title");
  private request = 0;
  constructor() {
    effect(() => {
      const item = this.item();
      const page = this.nav.page();
      if (page.panel === "apercu" && page.section.kind === "draft")
        this.saved();
      this.catalog();
      untracked(() => {
        this.copied.set("");
        if (item.kind === "agent") void this.refresh();
        else {
          this.request++;
          this.config.set(null);
          this.message.set("");
        }
        if (!document.activeElement?.closest(".order"))
          this.title()?.nativeElement.focus({ preventScroll: true });
      });
    });
  }
  async refresh() {
    const n = ++this.request;
    this.message.set("");
    this.config.set(null);
    const preview = this.editing() && this.panel() === "apercu";
    if (preview && !this.valid()) return;
    try {
      const info = await configuration(
        this.item().id,
        this.catalog().revision,
        preview ? this.current() : undefined,
      );
      if (n === this.request) this.config.set(info);
    } catch (e) {
      if (n === this.request) this.message.set((e as Error).message);
    }
  }
  count(panel: Panel) {
    if (panel === "prompts" || panel === "skills")
      return this.current()[panel].length;
    if (panel === "delegations") return this.current().delegates.length;
    return null;
  }
  uses(id: string) {
    return this.available().filter(
      (x) =>
        x.kind === "agent" && (x.prompts.includes(id) || x.skills.includes(id)),
    );
  }
  label(link: Resource) {
    const source = this.catalog().items[link.id];
    if (!source) return "Nouveau";
    if (
      link.content !== source.content ||
      link.description !== source.description
    )
      return "Copie modifiée";
    const n = this.uses(link.id).length;
    return n > 1 ? "Partagé par " + n + " agents" : "Catalogue";
  }
  startDraft(resume = false) {
    const item = this.item();
    const panel = this.panel();
    if (resume && this.saved()) {
      this.nav.open(item, true, this.saved()!.position);
      return;
    }
    if (panel === "delegations" || panel === "format") {
      this.nav.open(item, true, { panel, focus: "" });
    } else if (panel === "prompts" || panel === "skills") {
      const entry = this.active();
      if (
        entry &&
        this.saved() &&
        !this.saved()!.draft[panel].some((r) => r.id === entry.id)
      ) {
        if (
          !confirm(
            "Cette ressource a été retirée du brouillon. Voulez-vous la réintégrer ?",
          )
        )
          return;
        const d = this.saved()!.draft;
        this.drafts.save(
          item,
          { ...d, [panel]: [...d[panel], entry] },
          { panel, focus: entry.id },
        );
      }
      this.nav.open(item, true, { panel, focus: entry?.id ?? "" });
    } else {
      this.nav.open(
        item,
        true,
        this.drafts.resume(item) ?? { panel: "instructions", focus: "" },
      );
    }
  }
  patch(change: Partial<Draft>, focus?: string) {
    if (!this.editing()) return;
    const panel = this.panel();
    const picked =
      panel === "prompts" || panel === "skills" ? this.active()?.id : "";
    this.drafts.save(
      this.item(),
      { ...this.current(), ...change },
      { panel, focus: focus ?? picked ?? "" },
    );
    // A field blur can be followed by another edit before the next animation frame.
    if (panel === "format") this.changeDetector.detectChanges();
  }
  update(change: Partial<Resource>) {
    const group = this.group();
    this.patch({
      [group]: this.current()[group].map((v) =>
        v.id === this.active()?.id ? { ...v, ...change } : v,
      ),
    });
  }
  add(id: string) {
    if (!id) return;
    const group = this.group();
    const kind = group === "skills" ? "skill" : "prompt";
    const entry =
      id === "new"
        ? {
            id: "draft." + kind + "-" + crypto.randomUUID().slice(0, 8),
            name: "",
            description: "",
            content: "",
          }
        : resource(this.catalog().items[id]);
    this.patch({ [group]: [...this.current()[group], entry] }, entry.id);
    this.nav.panel(group, entry.id);
  }
  remove(entry: Resource) {
    if (
      !confirm(
        "Retirer « " +
          (entry.name || "Sans nom") +
          " » de ce brouillon ? Les modifications de cette copie seront perdues.",
      )
    )
      return;
    const group = this.group();
    const rest = this.current()[group].filter((x) => x.id !== entry.id);
    this.patch({ [group]: rest }, rest[0]?.id ?? "");
    this.nav.panel(group, rest[0]?.id);
  }
  reset() {
    if (
      !confirm(
        "Supprimer le brouillon de cet agent ? La version publiée reste intacte.",
      )
    )
      return;
    this.drafts.save(this.item(), this.published(), {
      panel: "instructions",
      focus: "",
    });
    this.nav.open(this.item());
  }
  run() {
    this.launch.emit({
      agent: this.item(),
      draft: this.editing() ? this.current() : undefined,
    });
  }
  async copy(value: string) {
    try {
      await navigator.clipboard.writeText(value);
      this.copied.set(value);
      setTimeout(() => this.copied.set(""), 1600);
    } catch {
      this.message.set(
        "Copie indisponible. Sélectionnez le texte pour le copier.",
      );
    }
  }
}
