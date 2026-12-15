import {
  ChangeDetectorRef,
  Component,
  ElementRef,
  HostListener,
  inject,
  signal,
  viewChild,
} from "@angular/core";
import { Icon } from "./icon";
import { Reply } from "./reply";
import { Activity, receive, StreamError, display } from "./activity";
import { ActivityPanel } from "./activity-panel";
import type { Definition } from "./main";
import { editorUrl, parseContract, wireDraft, type Draft } from "./playground";

class Conversation {
  readonly turns = signal<
    {
      question: string;
      answer: string;
      simulated: boolean;
      trace?: string[];
      activity?: Activity;
    }[]
  >([]);
  readonly pending = signal("");
  readonly latest = signal<Activity | null>(null);
  readonly panel = signal<Activity | null>(null);
  abort?: AbortController;
  readonly error = signal("");
  readonly draft = signal("");
  readonly raw = signal(false);
  readonly scenario = signal("");
  textMode = false;
  initialized = false;
}

@Component({
  selector: "studio-chat",
  imports: [Icon, ActivityPanel, Reply],
  templateUrl: "./agent-chat.html",
  styleUrl: "./agent-chat.css",
})
export class AgentChat {
  readonly narrow = signal(innerWidth <= 850);
  @HostListener("window:resize") measure() {
    this.narrow.set(innerWidth <= 850);
  }
  private readonly changeDetector = inject(ChangeDetectorRef);
  private readonly modal =
    viewChild.required<ElementRef<HTMLDialogElement>>("modal");
  private readonly field =
    viewChild.required<ElementRef<HTMLTextAreaElement>>("field");
  private readonly log = viewChild.required<ElementRef<HTMLElement>>("log");
  private readonly threads = new Map<string, Conversation>();
  readonly agent = signal<Definition | null>(null);
  readonly thread = signal(new Conversation());
  readonly simulated = signal<boolean | null>(null);
  readonly unavailable = signal(false);
  readonly trial = signal<Draft | undefined>(undefined);
  readonly model = signal("");
  private readonly trials = new Map<
    string,
    { signature: string; thread: Conversation }
  >();

  async open(agent: Definition, draft?: Draft) {
    this.agent.set(agent);
    this.trial.set(draft);
    this.model.set("");
    let thread: Conversation;
    if (draft) {
      const signature = JSON.stringify(draft);
      const cached = this.trials.get(agent.id);
      thread =
        cached?.signature === signature ? cached.thread : new Conversation();
      this.trials.set(agent.id, { signature, thread });
    } else {
      thread = this.threads.get(agent.id) ?? new Conversation();
      this.threads.set(agent.id, thread);
    }
    this.thread.set(thread);
    if (agent.mode === "json" && !thread.initialized) {
      thread.initialized = true;
      const schema = draft
        ? parseContract(draft.inputSchema)
        : agent.inputSchema;
      thread.textMode =
        schema?.properties?.text?.type === "string" &&
        Object.keys(schema.properties).length === 1;
      thread.raw.set(!thread.textMode);
      this.example(agent.scenarios?.length ? "0" : "");
    }
    this.unavailable.set(false);
    this.simulated.set(null);
    // Render the selected thread before focus or input can reach the dialog.
    this.changeDetector.detectChanges();
    this.modal().nativeElement.showModal();
    if (agent.mode !== "json") this.scrollDown();
    try {
      const mode = await this.checkMode();
      if (this.thread() === thread) this.simulated.set(mode);
    } catch {
      if (this.thread() === thread) this.unavailable.set(true);
    }
  }

  private async checkMode(): Promise<boolean> {
    const response = await fetch("/admin/v1/status", {
      cache: "no-store",
      signal: AbortSignal.timeout(5000),
    });
    if (!response.ok) throw new Error();
    const { simulated, models } = await response.json();
    const profile = this.trial()?.model ?? this.agent()?.model;
    this.model.set(profile ? (models?.[profile] ?? "") : "");
    if (typeof simulated !== "boolean") throw new Error();
    return simulated;
  }

  example(index: string) {
    const thread = this.thread();
    const value =
      index === ""
        ? undefined
        : this.agent()?.scenarios?.[Number(index)]?.input;
    if (value !== undefined && !this.isText(value)) thread.raw.set(true);
    this.editJson(
      value === undefined
        ? ""
        : thread.raw()
          ? JSON.stringify(value, null, 2)
          : (value as { text: string }).text,
    );
    thread.scenario.set(index);
  }
  private isText(value: unknown): value is { text: string } {
    return (
      !!value &&
      typeof value === "object" &&
      "text" in value &&
      typeof value.text === "string" &&
      Object.keys(value).length === 1
    );
  }
  editJson(value: string) {
    const thread = this.thread();
    thread.panel.set(null);
    thread.latest.set(null);
    thread.draft.set(value);
    thread.turns.set([]);
    thread.error.set("");
    thread.scenario.set("");
  }
  toggleJson() {
    const thread = this.thread();
    if (thread.raw()) {
      try {
        const data = JSON.parse(thread.draft() || '{"text":""}');
        if (!this.isText(data)) throw Error();
        thread.draft.set(data.text);
      } catch {
        thread.error.set(
          "Le mode texte attend un seul champ text de type chaîne.",
        );
        return;
      }
    } else thread.draft.set(JSON.stringify({ text: thread.draft() }, null, 2));
    thread.raw.update((v) => !v);
    thread.error.set("");
  }
  async copyJson(value: string) {
    try {
      await navigator.clipboard.writeText(value);
    } catch {
      this.thread().error.set(
        "Copie indisponible. Sélectionnez le JSON pour le copier.",
      );
    }
  }
  reset() {
    const thread = this.thread();
    thread.panel.set(null);
    thread.latest.set(null);
    thread.turns.set([]);
    thread.error.set("");
    thread.draft.set("");
    this.field().nativeElement.focus();
  }

  onKeyDown(event: KeyboardEvent) {
    if (event.key !== "Enter" || event.shiftKey || event.isComposing) return;
    event.preventDefault();
    void this.send();
  }

  inspect(run: Activity, call?: number) {
    run.selected.set(call ?? null);
    this.thread().panel.set(run);
  }
  stop() {
    this.thread().abort?.abort();
  }

  async send() {
    const agent = this.agent();
    const trial = this.trial();
    const thread = this.thread();
    const question = thread.draft().trim();
    const mode = this.simulated();
    if (!agent || !question || thread.pending() || mode === null) return;
    let payload: unknown = question;
    if (agent.mode === "json") {
      try {
        payload = thread.raw()
          ? JSON.parse(question)
          : { text: thread.draft() };
        if (!payload || typeof payload !== "object" || Array.isArray(payload))
          throw Error();
      } catch {
        thread.error.set("Saisissez un objet JSON valide.");
        return;
      }
    }
    const controller = (thread.abort = new AbortController());
    const activity = new Activity(question);
    thread.latest.set(activity);
    thread.panel.set(null);
    thread.pending.set(question);
    if (agent.mode === "json") thread.turns.set([]);
    else thread.draft.set("");
    thread.error.set("");
    if (agent.mode !== "json") this.scrollDown();
    try {
      const current = await this.checkMode();
      if (current !== mode) {
        if (this.thread() === thread) this.simulated.set(current);
        thread.error.set(
          "Le mode a changé. Vérifiez le mode affiché avant de renvoyer le message.",
        );
        thread.draft.set(question);
        return;
      }
      // L’API est sans état. Limiter le contexte au fil de cet agent.
      const history = thread
        .turns()
        .filter((turn) => !turn.simulated)
        .slice(-6)
        .map(({ question, answer }) => ({ question, answer }));
      const input =
        mode || !history.length || agent.mode === "json"
          ? payload
          : "Historique de la conversation (JSON)\n" +
            JSON.stringify(history) +
            "\n\nNouveau message\n" +
            question;
      const response = await fetch(
        trial
          ? editorUrl(agent.id) + "/test"
          : "/api/v1/agents/" + encodeURIComponent(agent.id) + "/invoke",
        {
          method: "POST",
          headers: {
            "Content-Type": "application/json",
            "X-Studio-Stream": "1",
          },
          body: JSON.stringify(
            trial ? { input, draft: wireDraft(trial) } : { input },
          ),
          signal: AbortSignal.any([
            controller.signal,
            AbortSignal.timeout(150000),
          ]),
        },
      );
      if ([400, 409, 502].includes(response.status)) {
        const info = await response.json();
        thread.error.set(info.message || "Vérifiez les données saisies.");
        thread.draft.set(question);
        return;
      }
      if (!response.ok) throw new Error();
      const result = await receive(response, (event) => {
        const visible =
          this.thread() === thread && this.modal().nativeElement.open;
        const log = visible ? this.log().nativeElement : null;
        const following =
          log && log.scrollHeight - log.scrollTop - log.clientHeight < 80;
        activity.record(event);
        if (
          event.type === "start" &&
          event.root &&
          matchMedia("(min-width:851px)").matches
        )
          thread.panel.set(activity);
        if (following && agent.mode !== "json") this.scrollDown();
      });
      if (result.output == null) throw new Error();
      thread.turns.update((turns) => [
        ...turns,
        {
          question,
          answer: display(result.output),
          activity: activity.root() ? activity : undefined,
          trace: trial ? result.trace : undefined,
          simulated: result.simulated ?? mode,
        },
      ]);
    } catch (error) {
      activity.interrupt(controller.signal.aborted);
      thread.draft.set(question);
      thread.error.set(
        controller.signal.aborted
          ? "Lecture interrompue. Le message est conservé."
          : error instanceof StreamError
            ? error.message
            : error instanceof DOMException && error.name === "TimeoutError"
              ? "Délai de réponse dépassé. Le message est conservé."
              : "Réponse indisponible. Vérifiez la connexion au serveur local.",
      );
    } finally {
      thread.abort = undefined;
      thread.pending.set("");
      if (this.thread() === thread) this.scrollDown();
    }
  }

  private scrollDown() {
    requestAnimationFrame(() => {
      const log = this.log().nativeElement;
      if (this.agent()?.mode === "json" && !this.thread().turns().length)
        return;
      log.scrollTop = log.scrollHeight;
    });
  }
}
