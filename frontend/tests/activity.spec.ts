import { test, expect } from "@playwright/test";

test.beforeEach(async ({ page }) => {
  await page.route("**/api/**", (route) => route.abort());
  await page.route("**/admin/v1/editor/**/test", (route) => route.abort());
  await page.route("**/admin/v1/status", (route) =>
    route.fulfill({ json: { simulated: true } }),
  );
  await page.addInitScript(() => {
    const original = window.fetch.bind(window);
    const encoder = new TextEncoder();
    window.fetch = async (url, options) => {
      if (!/\/(invoke|test)$/.test(String(url))) return original(url, options);
      if (new Headers(options?.headers).get("X-Studio-Stream") !== "1")
        throw Error("Missing stream request");
      const stream = new ReadableStream<Uint8Array>({
        start(controller) {
          options?.signal?.addEventListener("abort", () =>
            controller.error(options.signal!.reason),
          );
          (window as any).emit = (event: any) => {
            if (event === null) {
              controller.close();
              return;
            }
            const bytes = encoder.encode(JSON.stringify(event) + "\n");
            for (let i = 0; i < bytes.length; i += 7)
              controller.enqueue(bytes.slice(i, i + 7));
          };
          (window as any).emit({
            type: "start",
            call: 1,
            root: true,
            agent: "platform.default",
            name: "Assistant général",
            icon: "bot",
            model: "standard",
            mode: "chat",
          });
        },
      });
      return new Response(stream, {
        headers: { "Content-Type": "application/x-ndjson" },
      });
    };
  });
});

test("Suivre un sous-agent avant la fin puis retrouver les deux appels", async ({
  page,
}) => {
  await page.goto(
    "http://localhost:4200/#brouillons/platform.default/delegations",
  );
  await page
    .getByLabel("Ajouter un agent délégué")
    .selectOption("finance.analyst");
  await page.getByRole("button", { name: "Tester le brouillon" }).click();
  const popup = page.getByRole("dialog");
  await popup.getByLabel("Message", { exact: true }).fill("Analyse le budget");
  await popup.getByRole("button", { name: "Envoyer" }).click();
  await expect(popup.getByText("En direct", { exact: true })).toBeVisible();
  const emit = async (...events: unknown[]) =>
    page.evaluate(
      (events) => events.forEach((e) => (window as any).emit(e)),
      events,
    );
  const finance = {
    type: "start",
    call: 2,
    root: false,
    agent: "finance.analyst",
    name: "Analyste financier",
    icon: "chart",
    model: "reasoning",
    task: "Calculer l’écart",
    mode: "chat",
  };
  await emit(
    finance,
    { type: "skill", call: 2, id: "shared.synthesis", name: "Synthèse" },
    { type: "summary", call: 2, round: 2, value: "Comparaison des montants." },
    { type: "text", call: 2, round: 2, value: "Écart de " },
  );
  const panel = popup.locator("studio-activity");
  await expect(panel.locator(".response")).toHaveText("Écart de");
  await expect(panel.locator(".summary")).toHaveText(
    "Comparaison des montants.",
  );
  await expect(panel.locator(".task")).toHaveText("Calculer l’écart");
  await expect(panel.locator(".skills")).toHaveText("Synthèse");
  await expect(popup.locator(".answer")).toHaveCount(0);
  await panel.locator(".child").click();
  await emit({ type: "text", call: 2, round: 2, value: "30 €" });
  await expect(panel.locator(".response")).toHaveText("Écart de 30 €");
  await emit(
    { type: "finish", call: 2, output: "Écart de 30 €" },
    { ...finance, call: 3, task: "Vérifier le taux" },
    { type: "finish", call: 3, output: "3 %" },
    { type: "text", call: 1, round: 4, value: "Résultat" },
  );
  await expect(popup.locator(".answer")).toHaveText("Résultat");
  await expect(panel.locator(".response")).toHaveText("Écart de 30 €");
  await emit(
    { type: "finish", call: 1, output: "Résultat confirmé" },
    { type: "done", output: "Résultat confirmé", simulated: true },
    null,
  );
  await expect(popup.locator(".answer")).toHaveText("Résultat confirmé");
  await page.setViewportSize({ width: 375, height: 720 });
  await popup.getByRole("button", { name: "Fermer l’activité" }).click();
  await popup.locator(".activity-links button").last().click();
  await expect(panel.locator(".task")).toHaveText("Vérifier le taux");
  await expect(panel.locator(".response")).toHaveText("3 %");
  await expect(panel.locator(".summary")).toHaveCount(0);
  expect(await popup.evaluate((el) => el.scrollWidth - el.clientWidth)).toBe(0);
});

test("Un flux interrompu ne devient pas une réponse et conserve le message", async ({
  page,
}) => {
  await page.goto("http://localhost:4200/#agents/platform.default");
  await page.getByRole("button", { name: "Discuter", exact: true }).click();
  const dialog = page.getByRole("dialog");
  const field = dialog.getByLabel("Message", { exact: true });
  await field.fill("Exemple");
  await field.press("Enter");
  await expect(dialog.getByText("En direct", { exact: true })).toBeVisible();
  await page.evaluate(() => {
    (window as any).emit({ type: "text", call: 1, round: 1, value: "Début" });
    (window as any).emit(null);
  });
  await expect(dialog.getByRole("alert")).toContainText("interrompu");
  await expect(dialog.locator(".message.answer")).toHaveCount(0);
  await expect(field).toHaveValue("Exemple");
  await field.press("Enter");
  await expect(dialog.getByText("En direct", { exact: true })).toBeVisible();
  await dialog.getByRole("button", { name: "Arrêter la réponse" }).click();
  await expect(dialog.getByRole("alert")).toContainText("Lecture interrompue");
  await expect(field).toHaveValue("Exemple");
});
