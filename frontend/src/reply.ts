import { Pipe, PipeTransform } from "@angular/core";
import { Marked } from "marked";

const escape = (text: string) =>
  text.replaceAll("&", "&amp;").replaceAll("<", "&lt;").replaceAll(">", "&gt;");
const markdown = new Marked({
  breaks: true,
  renderer: {
    // Model output must never load remote assets or introduce arbitrary HTML.
    html: ({ text }) => escape(text),
    image: ({ text }) => escape(text),
    link({ tokens }) {
      return this.parser.parseInline(tokens);
    },
  },
});

@Pipe({ name: "reply" })
export class Reply implements PipeTransform {
  transform(text: string): string {
    try {
      return markdown.parse(text, { async: false });
    } catch {
      return escape(text);
    }
  }
}
