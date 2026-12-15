import { Component, computed, input, output, signal } from "@angular/core";
import { Icon } from "./icon";
import type { Definition } from "./main";
import { configuration, parseContract, type Draft } from "./playground";

type Field = { type: string; enum?: string[]; description?: string };
const types = ["string", "number", "integer", "boolean"];
function simpleFields(schema: any) {
  if (
    !schema?.properties ||
    schema.additionalProperties !== false ||
    !Array.isArray(schema.required) ||
    Object.keys(schema).some(
      (k) =>
        ![
          "type",
          "properties",
          "required",
          "additionalProperties",
          "description",
          "title",
          "$schema",
        ].includes(k),
    )
  )
    return null;
  const fields = Object.entries<Field>(schema.properties);
  if (
    fields.length !== schema.required.length ||
    !fields.every(
      ([name, f]) =>
        schema.required.includes(name) &&
        types.includes(f?.type) &&
        Object.keys(f).every((key) =>
          ["type", "enum", "description"].includes(key),
        ) &&
        (f.enum === undefined ||
          (f.type === "string" &&
            Array.isArray(f.enum) &&
            f.enum.every(
              (x) =>
                typeof x === "string" && x.trim() === x && !x.includes(","),
            ))),
    )
  )
    return null;
  return fields;
}
@Component({
  selector: "studio-json-format",
  imports: [Icon],
  templateUrl: "./json-format.html",
  styleUrl: "./json-format.css",
})
export class JsonFormat {
  readonly agent = input.required<Definition>();
  readonly draft = input.required<Draft>();
  readonly editing = input.required<boolean>();
  readonly edit = output<void>();
  readonly instructions = output<void>();
  readonly modify = output<Partial<Draft>>();
  readonly raw = signal(false);
  readonly schema = computed(() => parseContract(this.draft().outputSchema));
  readonly fields = computed(() => simpleFields(this.schema()));
  readonly inputValid = computed(
    () => !!parseContract(this.draft().inputSchema),
  );
  readonly example = computed(() => {
    const fields = this.fields();
    if (!fields) return "";
    const expected = this.agent().scenarios?.[0]?.expected as
      Record<string, unknown> | undefined;
    return JSON.stringify(
      Object.fromEntries(
        fields.map(([name, f]) => {
          const v = expected?.[name];
          return [
            name,
            f.enum?.[0] ??
              (typeof v === f.type
                ? v
                : f.type === "string"
                  ? "…"
                  : f.type === "boolean"
                    ? true
                    : 0),
          ];
        }),
      ),
      null,
      2,
    );
  });
  readonly issue = signal("");
  readonly verified = signal<Draft | null>(null);
  readonly checking = signal(false);
  change(update: Partial<Draft>) {
    this.issue.set("");
    this.verified.set(null);
    this.modify.emit(update);
  }
  private write(fields: [string, Field][]) {
    const schema = {
      ...this.schema(),
      properties: Object.fromEntries(fields),
      required: fields.map(([name]) => name),
    };
    this.change({ outputSchema: JSON.stringify(schema, null, 2) });
  }
  add() {
    const fields = this.fields()!;
    let n = 1;
    while (fields.some(([name]) => name === "champ" + n)) n++;
    this.write([...fields, ["champ" + n, { type: "string" }]]);
  }
  remove(index: number) {
    this.write(this.fields()!.filter((_, i) => index !== i));
  }
  update(index: number, key: string, el: HTMLInputElement | HTMLSelectElement) {
    const fields = [...this.fields()!];
    let [name, field] = fields[index];
    const value = el.value.trim();
    if (key === "name") {
      if (!value || fields.some(([n], i) => n === value && i !== index)) {
        el.value = name;
        this.issue.set("Chaque champ doit avoir un nom unique et non vide.");
        return;
      }
      name = value;
    } else if (key === "enum") {
      const values = Array.from(
        new Set(
          value
            .split(",")
            .map((x) => x.trim())
            .filter(Boolean),
        ),
      );
      field = { ...field, enum: values.length ? values : undefined };
    } else if (key === "description")
      field = { ...field, description: el.value || undefined };
    else field = { ...field, type: value, enum: undefined };
    fields[index] = [name, field];
    this.write(fields);
  }
  async validate() {
    const d = this.draft();
    this.issue.set("");
    this.checking.set(true);
    try {
      await configuration(this.agent().id, d.revision, d);
      if (this.draft() === d) this.verified.set(d);
    } catch (error) {
      if (this.draft() === d) this.issue.set((error as Error).message);
    } finally {
      this.checking.set(false);
    }
  }
  reset() {
    if (
      confirm(
        "Rétablir les deux schémas publiés et conserver les autres modifications ?",
      )
    ) {
      this.change({
        inputSchema: JSON.stringify(this.agent().inputSchema, null, 2),
        outputSchema: JSON.stringify(this.agent().outputSchema, null, 2),
      });
      this.raw.set(false);
    }
  }
}
