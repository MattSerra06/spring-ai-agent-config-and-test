import { computed, signal } from "@angular/core";

type Start = {
  type: "start";
  call: number;
  agent: string;
  root: boolean;
  model: string;
  mode: string;
  name: string;
  task: unknown;
  icon: string;
};
type Event =
  | Start
  | { type: "summary" | "text"; call: number; value: string; round: number }
  | { type: "skill"; call: number; id: string; name: string }
  | { type: "finish"; call: number; output: unknown }
  | { type: "failed"; call: number };
export interface Result {
  output: unknown;
  simulated: boolean;
  trace?: string[];
}
type Frame =
  Event | ({ type: "done" } & Result) | { type: "error"; message: string };
export type Call = Omit<Start, "task"> & {
  task: string;
  answer: string;
  summary: string;
  skills: string[];
  state: "active" | "complete" | "failed" | "stopped";
  round?: number;
  summaryRound?: number;
};
export function display(value: unknown): string {
  return typeof value === "string" ? value : JSON.stringify(value, null, 2);
}

export class Activity {
  readonly calls = signal<Call[]>([]);
  readonly root = computed(() => this.calls()[0]);
  readonly children = computed(() => this.calls().slice(1));
  readonly running = computed(() =>
    [...this.calls()].reverse().find((c) => c.state === "active"),
  );
  readonly selected = signal<number | null>(null);
  readonly focus = computed(
    () =>
      this.calls().find((c) => c.call === this.selected()) ??
      this.running() ??
      this.calls().at(-1),
  );
  constructor(readonly question: string) {}
  record(event: Event) {
    if (event.type === "start") {
      this.calls.update((calls) => [
        ...calls,
        {
          ...event,
          task: event.root ? this.question : display(event.task),
          state: "active",
          answer: "",
          summary: "",
          skills: [],
        },
      ]);
      return;
    }
    this.calls.update((calls) =>
      calls.map((call): Call => {
        if (call.call !== event.call) return call;
        switch (event.type) {
          case "skill":
            return { ...call, skills: [...call.skills, event.name] };
          case "text":
            return {
              ...call,
              round: event.round,
              answer:
                (call.round === event.round ? call.answer : "") + event.value,
            };
          case "summary":
            return {
              ...call,
              summaryRound: event.round,
              summary:
                call.summary +
                (call.summary && call.summaryRound !== event.round
                  ? "\n\n"
                  : "") +
                event.value,
            };
          case "finish":
            return {
              ...call,
              state: "complete",
              answer: display(event.output),
            };
          case "failed":
            return { ...call, state: "failed" };
        }
      }),
    );
  }
  interrupt(stopped: boolean) {
    this.calls.update((calls) =>
      calls.map((c) =>
        c.state !== "active"
          ? c
          : { ...c, state: stopped ? "stopped" : "failed" },
      ),
    );
  }
}

export class StreamError extends Error {}

// A transport chunk may end in the middle of a UTF-8 character or an event.
export async function receive(
  response: Response,
  onEvent: (event: Event) => void,
): Promise<Result> {
  if (!response.headers.get("content-type")?.includes("application/x-ndjson"))
    return response.json();
  if (!response.body)
    throw new StreamError("Le serveur n’a pas envoyé de réponse.");
  const reader = response.body.pipeThrough(new TextDecoderStream()).getReader();
  let buffer = "";
  try {
    while (true) {
      const { value, done } = await reader.read();
      buffer += value ?? "";
      const lines = buffer.split("\n");
      buffer = done ? "" : lines.pop()!;
      for (const line of lines) {
        if (!line.trim()) continue;
        const event: Frame = JSON.parse(line);
        if (event.type === "error") throw new StreamError(event.message);
        if (event.type === "done") return event;
        onEvent(event);
      }
      if (done)
        throw new StreamError(
          "Le flux a été interrompu avant la fin de la réponse.",
        );
    }
  } finally {
    await reader.cancel().catch(() => {});
  }
}
