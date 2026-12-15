import { test, expect } from "@playwright/test";

test("La fiche, l’essai et le chat affichent le modèle du serveur", async ({
  page,
}) => {
  const { models } = await (
    await page.request.get("http://localhost:4200/admin/v1/status")
  ).json();
  await page.route("**/api/**", (route) =>
    route.fulfill({
      status: 502,
      json: { message: models.reasoning + " · Clé OpenAI refusée. (HTTP 401)" },
    }),
  );
  await page.route("**/admin/v1/editor/**/test", (route) => route.abort());
  await page.goto("http://localhost:4200/");
  const button = (name: string) =>
    page.getByRole("button", { name, exact: true });
  await button("Analyste financier").click();
  await expect(page.locator(".model b")).toHaveText(models.reasoning);
  await button("Créer un brouillon").click();
  const select = page.getByLabel("Modèle", { exact: true });
  await expect(select.locator("option:checked")).toContainText(
    models.reasoning,
  );
  await select.selectOption("standard");
  await expect(select.locator("option:checked")).toContainText(models.standard);
  await button("Tester le brouillon").click();
  await expect(page.locator(".mode")).toContainText(models.standard);
  await page.keyboard.press("Escape");
  await button("Version publiée").click();
  await button("Discuter").click();
  await expect(page.locator(".mode")).toContainText(models.reasoning);
  await page.getByLabel("Message", { exact: true }).fill("test");
  await button("Envoyer").click();
  await expect(page.getByRole("alert")).toContainText("HTTP 401");
  await expect(page.getByLabel("Message", { exact: true })).toHaveValue("test");
});

test("Le brouillon reste propre à l’agent et ne fuit pas dans Discuter", async ({
  page,
}) => {
  const live: unknown[] = [];
  const trials: any[] = [];
  await page.route("**/api/**", (route) => {
    live.push(route.request().postDataJSON());
    return route.fulfill({
      json: { output: "Version publiée", simulated: false },
    });
  });
  await page.route("**/admin/v1/editor/**/test", (route) => {
    trials.push(route.request().postDataJSON());
    return route.fulfill({
      json: {
        output: "Réponse privée",
        simulated: false,
        trace: ["Simulation"],
      },
    });
  });
  await page.route("**/admin/v1/status", (route) =>
    route.fulfill({ json: { simulated: false } }),
  );
  await page.goto("http://localhost:4200/");
  const button = (name: string) =>
    page.getByRole("button", { name, exact: true });
  await button("Assistant général").click();
  const inspector = page.locator("studio-inspector");
  const prompt = inspector.locator(".prompt-blocks");
  await expect(prompt).toContainText("Utilise des mots précis");
  await expect(prompt).not.toContainText("load_skill");
  const selection = await prompt.evaluate((element) => {
    const range = document.createRange();
    range.selectNodeContents(element);
    const selected = window.getSelection()!;
    selected.removeAllRanges();
    selected.addRange(range);
    const text = selected.toString();
    selected.removeAllRanges();
    return text;
  });
  expect(selection).toEqual(
    (await prompt.locator("pre").allTextContents()).join("\n\n"),
  );
  await expect(inspector.locator(".tool-name")).toContainText("load_skill");
  await prompt.getByRole("button", { name: /Style clair/ }).click();
  await button("Modifier pour cet agent").click();
  await page.getByLabel("Contenu de la ressource").fill("Écris en vers.");
  await inspector.getByRole("button", { name: /^Skills/ }).click();
  await page.getByLabel("Ajouter un skill").selectOption("new");
  await page.getByLabel("Nom de la ressource").fill("Versification");
  await page.getByLabel("Description du skill").fill("Pour les poèmes");
  await page.getByLabel("Contenu de la ressource").fill("Rime en AABB");
  await button("Prompt complet").click();
  await expect(prompt).toContainText("Écris en vers.");
  await expect(prompt).not.toContainText("Pour les poèmes");
  await expect(inspector.locator(".skill-link").last()).toContainText(
    "Pour les poèmes",
  );
  await expect(prompt).not.toContainText("Rime en AABB");
  await page.reload();
  await page
    .locator("nav")
    .getByRole("button", { name: "Mes brouillons" })
    .click();
  await expect(page.locator(".draft-row")).toHaveCount(1);
  await button("Reprendre").click();
  await expect(page.getByLabel("Nom de la ressource")).toHaveValue(
    "Versification",
  );
  await expect(page.getByLabel("Contenu de la ressource")).toHaveValue(
    "Rime en AABB",
  );
  await button("Prompt complet").click();
  await expect(prompt).toContainText("Écris en vers.");
  await button("Tester le brouillon").click();
  const field = page.getByLabel("Message", { exact: true });
  await field.fill("question privée");
  await button("Envoyer").click();
  await expect(page.getByText("Réponse privée")).toBeVisible();
  expect(trials[0].draft.skills.at(-1).content).toBe("Rime en AABB");
  await page.keyboard.press("Escape");
  await button("Version publiée").click();
  await expect(prompt).toContainText("Utilise des mots précis");
  await expect(prompt).not.toContainText("Écris en vers.");
  await button("Discuter").click();
  await expect(page.getByText("Réponse privée")).toHaveCount(0);
  await field.fill("question en direct");
  await button("Envoyer").click();
  await expect(page.locator(".answer")).toHaveText("Version publiée");
  expect(live).toEqual([{ input: "question en direct" }]);
  await page.keyboard.press("Escape");
  await page
    .locator("nav")
    .getByRole("button", { name: "Agents", exact: true })
    .click();
  await button("Rédacteur").click();
  await expect(prompt).toContainText("Utilise des mots précis");
  await expect(prompt).not.toContainText("Écris en vers.");
  await page
    .locator("nav")
    .getByRole("button", { name: "Agents", exact: true })
    .click();
  await button("Reprendre le brouillon de Assistant général").click();
  page.once("dialog", (d) => d.accept());
  await button("Supprimer le brouillon").click();
  await expect(page.locator(".draft-count")).toHaveText("0");
  await expect(prompt).not.toContainText("Écris en vers.");
  await expect(prompt).toContainText("Utilise des mots précis");
});
