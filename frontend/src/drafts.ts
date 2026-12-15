import { Injectable, signal } from "@angular/core";
import type { Catalog, Definition } from "./main";
import {
  draftKey,
  fromPublished,
  parseContract,
  type Draft,
} from "./playground";
import { panels, type Position } from "./navigation";

export interface SavedDraft {
  draft: Draft;
  updated: number;
  position: Position;
  changes: string[];
  temporary?: boolean;
}

export function validSchemas(d: Draft) {
  return (
    (d.inputSchema === undefined && d.outputSchema === undefined) ||
    !!(parseContract(d.inputSchema) && parseContract(d.outputSchema))
  );
}
export function validDraft(d: Draft) {
  return (
    validSchemas(d) &&
    !!d.content.trim() &&
    d.prompts
      .concat(d.skills)
      .every((v) => v.name.trim() && v.content.trim()) &&
    d.skills.every((v) => v.description.trim())
  );
}

function summary(draft: Draft, base: Draft) {
  const modified: string[] = [];
  if (draft.model !== base.model) modified.push("Modèle");
  if (draft.content !== base.content) modified.push("Instructions");
  if (JSON.stringify(draft.prompts) !== JSON.stringify(base.prompts))
    modified.push("Prompts");
  if (JSON.stringify(draft.skills) !== JSON.stringify(base.skills))
    modified.push("Skills");
  if (JSON.stringify(draft.delegates) !== JSON.stringify(base.delegates))
    modified.push("Délégations");
  if (
    draft.inputSchema !== base.inputSchema ||
    draft.outputSchema !== base.outputSchema
  )
    modified.push("Format JSON");
  return modified;
}

@Injectable({ providedIn: "root" })
export class Drafts {
  readonly records = signal(new Map<string, SavedDraft>());
  readonly unavailable = signal(false);
  private catalog?: Catalog;
  constructor() {
    window.addEventListener("storage", (e) => {
      if (this.catalog && (!e.key || e.key.startsWith("studio.draft.v1.")))
        this.load(this.catalog);
    });
  }
  load(catalog: Catalog) {
    const records = new Map<string, SavedDraft>();
    this.unavailable.set(false);
    for (const item of Object.values(catalog.items)) {
      if (item.kind !== "agent") continue;
      const unsaved = this.records().get(item.id);
      if (unsaved?.temporary && unsaved.draft.revision === catalog.revision) {
        records.set(item.id, unsaved);
        continue;
      }
      try {
        const raw = localStorage.getItem(draftKey(item.id, catalog.revision));
        if (!raw) continue;
        // Existing drafts have no timestamp or navigation metadata.
        const { updated, position, ...draft } = JSON.parse(raw);
        const base = fromPublished(catalog, item);
        draft.delegates ??= base.delegates;
        if (item.mode === "json") {
          draft.inputSchema ??= base.inputSchema;
          draft.outputSchema ??= base.outputSchema;
          if (
            typeof draft.inputSchema !== "string" ||
            typeof draft.outputSchema !== "string"
          )
            throw Error();
        }
        if (
          !Array.isArray(draft.delegates) ||
          !draft.delegates.every(
            (id: string) => catalog.items[id]?.kind === "agent",
          ) ||
          draft.revision !== catalog.revision ||
          typeof draft.content !== "string" ||
          !["standard", "reasoning"].includes(draft.model) ||
          ![draft.prompts, draft.skills].every(
            (group) =>
              Array.isArray(group) &&
              group.every(
                (link) =>
                  typeof link?.id === "string" &&
                  typeof link.name === "string" &&
                  typeof link.description === "string" &&
                  typeof link.content === "string",
              ),
          )
        )
          throw Error();
        const changes = summary(draft, base);
        const first = changes.includes("Prompts")
          ? "prompts"
          : changes.includes("Skills")
            ? "skills"
            : "instructions";
        const resume =
          panels.some((p) => p.key === position?.panel) &&
          typeof position?.focus === "string"
            ? position
            : { panel: first, focus: "" };
        if (changes.length)
          records.set(item.id, {
            draft,
            changes,
            updated: Number.isFinite(updated) ? updated : 0,
            position: resume,
          });
      } catch {
        this.unavailable.set(true);
      }
    }
    this.catalog = catalog;
    this.records.set(records);
  }
  save(item: Definition, draft: Draft, position: Position) {
    if (!this.catalog || draft.revision !== this.catalog.revision) return;
    const changes = summary(draft, fromPublished(this.catalog, item));
    const key = draftKey(item.id, draft.revision);
    const next = new Map(this.records());
    const record: SavedDraft = {
      draft,
      changes,
      updated: Date.now(),
      position,
    };
    try {
      if (changes.length)
        localStorage.setItem(
          key,
          JSON.stringify({ ...draft, updated: record.updated, position }),
        );
      else localStorage.removeItem(key);
    } catch {
      record.temporary = true;
      this.unavailable.set(true);
    }
    if (changes.length) next.set(item.id, record);
    else next.delete(item.id);
    this.records.set(next);
  }
  resume(item: Definition) {
    return this.records().get(item.id)?.position;
  }
}
