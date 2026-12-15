import { test, expect } from "@playwright/test";
const home = "http://localhost:4200/";
test.beforeEach(async ({ page }) => {
  await page.route("**/api/**", (route) => route.abort());
  await page.route("**/admin/v1/editor/**/test", (route) => route.abort());
  await page.route("**/admin/v1/status", (route) =>
    route.fulfill({ json: { simulated: true } }),
  );
});

test("Les deux listes réordonnent les sources et les délégations restent locales", async ({
  page,
}) => {
  const btn = (name: string) => page.getByRole("button", { name, exact: true });
  const tab = (name: string) =>
    page.locator(".tabs").getByRole("button", { name });
  await page.goto(home + "#brouillons/platform.default/prompts");
  await page.getByLabel("Ajouter un prompt").selectOption("shared.fidelity");
  await btn("Monter Fidélité aux sources").click();
  await expect(page.locator("main h2")).toHaveText("Fidélité aux sources");
  await tab("Prompt complet").click();
  const blocks = page.locator(".source");
  await expect(blocks).toHaveCount(3);
  await expect(blocks.nth(1)).toHaveAccessibleName(/Fidélité aux sources/);
  await expect(blocks.last()).toHaveAccessibleName(/Style clair/);
  await btn("Descendre Fidélité aux sources").click();
  await expect(blocks.nth(1)).toHaveAccessibleName(/Style clair/);
  await page.locator(".skill-link").click();
  await expect(page.locator("main h2")).toHaveText("Synthèse");
  await tab("Agents délégués").click();
  const picker = page.getByLabel("Ajouter un agent délégué");
  await picker.selectOption("finance.analyst");
  await btn("Retirer Traducteur").click();
  await page.reload();
  await expect(btn("Retirer Analyste financier")).toBeVisible();
  await expect(btn("Retirer Traducteur")).toHaveCount(0);
  await tab("Prompt complet").click();
  await expect(blocks.nth(2)).toHaveAccessibleName(/Fidélité aux sources/);
  await btn("Version publiée").click();
  await expect(blocks).toHaveCount(2);
  await tab("Agents délégués").click();
  await expect(page.locator(".person")).toHaveCount(2);
  await expect(page.locator(".person").last()).toContainText("Traducteur");
  await page.goto(home + "#brouillons/platform.writer/delegations");
  await expect(picker.locator('[value="platform.default"]')).toBeDisabled();
});

test("Test JSON publié et contrat de sortie du brouillon", async ({ page }) => {
  const btn = (name: string) => page.getByRole("button", { name, exact: true });
  const sent: any[] = [];
  await page.route("**/api/**", (route) => {
    sent.push(route.request().postDataJSON());
    return route.fulfill({
      json: { simulated: true, output: { documentType: "QUOTE" } },
    });
  });
  await page.route("**/admin/v1/editor/**/test", (route) => {
    sent.push(route.request().postDataJSON());
    return route.fulfill({
      json: {
        simulated: true,
        output: { documentType: "INVOICE", montant: 650 },
      },
    });
  });
  await page.goto(home + "#agents/finance.document-classifier/format");
  await btn("Tester en JSON").click();
  await page.getByLabel("Texte du document").fill("Devis 30 €");
  await btn("Passer au JSON").click();
  const json = page.getByLabel("Entrée JSON", { exact: true });
  expect(JSON.parse(await json.inputValue())).toEqual({ text: "Devis 30 €" });
  await json.fill("{");
  await btn("Lancer le test").click();
  await expect(page.getByRole("alert")).toContainText("objet JSON");
  expect(sent).toHaveLength(0);
  await json.fill('{"text":"Devis 30 €"}');
  await btn("Lancer le test").click();
  await expect(page.locator(".json-test pre")).toContainText("QUOTE");
  expect(sent[0]).toEqual({ input: { text: "Devis 30 €" } });
  await page.keyboard.press("Escape");
  await btn("Créer un brouillon").click();
  await btn("+ Ajouter un champ").click();
  const field = page.getByLabel("Nom du champ").nth(1);
  await field.fill("montant");
  await field.blur();
  await expect(page.locator(".example pre")).toContainText('"montant"');
  await page.getByLabel("Type du champ").last().selectOption("number");
  await expect(page.locator(".example pre")).toContainText('"montant": 0');
  await page.reload();
  await expect(field).toHaveValue("montant");
  await btn("Vérifier les schémas").click();
  await expect(page.getByRole("status")).toContainText("validés");
  await btn("Tester le brouillon").click();
  await btn("Lancer le test").click();
  await expect(page.locator(".json-test pre")).toContainText('"montant": 650');
  expect(sent[1].draft.outputSchema.required).toEqual([
    "documentType",
    "montant",
  ]);
  expect(sent[1].draft.outputSchema.properties.montant.type).toBe("number");
  await page.keyboard.press("Escape");
  await btn("JSON Schema").click();
  await page.getByLabel("Schéma de sortie").fill("{");
  await expect(btn("Tester le brouillon")).toBeDisabled();
  await btn("Version publiée").click();
  await expect(btn("Tester en JSON")).toBeVisible();
  await page
    .locator(".tabs")
    .getByRole("button", { name: "Format JSON" })
    .click();
  await expect(page.locator(".example pre")).toContainText("documentType");
  await expect(page.locator(".example pre")).not.toContainText("montant");
});
