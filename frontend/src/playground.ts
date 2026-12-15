import type { Catalog, Definition } from "./main";

export type Group = "prompts" | "skills";
export interface Resource {
  id: string;
  name: string;
  description: string;
  content: string;
}
export interface Draft {
  revision: string;
  model: string;
  content: string;
  prompts: Resource[];
  skills: Resource[];
  delegates: string[];
  inputSchema?: string;
  outputSchema?: string;
}
export function parseContract(text?: string) {
  try {
    const schema = JSON.parse(text ?? "");
    return schema?.type === "object" ? schema : null;
  } catch {
    return null;
  }
}
export function wireDraft(draft: Draft) {
  const { inputSchema, outputSchema, ...rest } = draft;
  if (inputSchema === undefined && outputSchema === undefined) return rest;
  return {
    ...rest,
    inputSchema: JSON.parse(inputSchema!),
    outputSchema: JSON.parse(outputSchema!),
  };
}
export function resource(d: Definition): Resource {
  return {
    id: d.id,
    name: d.name,
    description: d.description,
    content: d.content,
  };
}
export function fromPublished(catalog: Catalog, agent: Definition): Draft {
  const link = (id: string) => resource(catalog.items[id]);
  return {
    revision: catalog.revision,
    model: agent.model,
    content: agent.content,
    prompts: agent.prompts.map(link),
    skills: agent.skills.map(link),
    delegates: agent.delegates,
    ...(agent.mode === "json"
      ? {
          inputSchema: JSON.stringify(agent.inputSchema, null, 2),
          outputSchema: JSON.stringify(agent.outputSchema, null, 2),
        }
      : {}),
  };
}
export function editorUrl(id: string) {
  return "/admin/v1/editor/" + encodeURIComponent(id);
}
export function draftKey(id: string, revision: string) {
  return "studio.draft.v1." + revision + "." + id;
}
export interface Config {
  blocks: {
    kind: "agent" | "prompt" | "preferences";
    id: string;
    name: string;
    content: string;
  }[];
  model: string;
  models: Record<string, string>;
  systemPrompt: string;
}
export async function configuration(
  id: string,
  revision: string,
  draft?: Draft,
): Promise<Config> {
  const url = editorUrl(id);
  const response = draft
    ? await fetch(url + "/preview", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(wireDraft(draft)),
      })
    : await fetch(url + "?revision=" + encodeURIComponent(revision), {
        cache: "no-store",
      });
  if (response.status === 409)
    throw new Error("La version publiée a changé. Actualisez le catalogue.");
  if (!response.ok)
    throw new Error(
      response.status === 400
        ? (await response.json()).message || "Vérifiez la configuration."
        : "Impossible de charger la configuration.",
    );
  return response.json();
}
