import {
  Component,
  ElementRef,
  effect,
  input,
  output,
  viewChild,
} from "@angular/core";
import { Activity, type Call } from "./activity";
import { Icon } from "./icon";
import { Reply } from "./reply";

@Component({
  selector: "studio-activity",
  imports: [Icon, Reply],
  templateUrl: "./activity-panel.html",
  styleUrl: "./activity-panel.css",
})
export class ActivityPanel {
  readonly run = input.required<Activity>();
  readonly closePanel = output<void>();
  private readonly content = viewChild<ElementRef<HTMLElement>>("content");
  private last?: Call;
  constructor() {
    effect(() => {
      const focus = this.run().focus();
      const el = this.content()?.nativeElement;
      if (!el || !focus) return;
      const change =
        this.last?.call !== focus.call || this.last?.task !== focus.task;
      this.last = focus;
      if (change) el.scrollTop = 0;
      else if (
        focus.state === "active" &&
        el.scrollHeight - el.scrollTop - el.clientHeight < 60
      )
        requestAnimationFrame(() => {
          if (this.last?.call === focus.call) el.scrollTop = el.scrollHeight;
        });
    });
  }
  status(call: Call) {
    if (call.state === "failed") return "Échec";
    if (call.state === "stopped") return "Arrêté";
    if (call.state === "complete") return "Terminé";
    if (call.root && !this.run().running()?.root) return "En attente";
    if (call.answer) return "Rédaction";
    return "En cours";
  }
}
