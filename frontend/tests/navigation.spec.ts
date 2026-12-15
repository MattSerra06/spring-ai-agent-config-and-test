import { test, expect } from "@playwright/test";

test.beforeEach(async ({ page }) => {
  await page.route("**/api/**", (route) => route.abort());
  await page.route("**/admin/v1/editor/**/test", (route) => route.abort());
});

test("Délégations, retour à l’agent et liens directs", async ({ page }) => {
  await page.goto("http://localhost:4200/#agents/platform.default");
  const tabs = page.getByRole("group", { name: "Configuration de l’agent" });
  await tabs.getByRole("button", { name: /Agents délégués/ }).click();
  await expect(page.locator(".person")).toHaveCount(2);
  await page.getByRole("button", { name: /Agent délégué Rédacteur/ }).click();
  await expect(page.locator("h1")).toHaveText("Rédacteur");
  await page
    .getByRole("button", { name: "Assistant général", exact: true })
    .click();
  await expect(page.locator("main h2")).toHaveText("Agents délégués");
  await tabs.getByRole("button", { name: /Prompts associés/ }).click();
  await page.reload();
  await expect(page.locator("main h2")).toHaveText("Style clair");
  await page.goBack();
  await expect(page.locator("main h2")).toHaveText("Agents délégués");
});

test("Un brouillon existant sans métadonnées reste accessible", async ({
  page,
}) => {
  const catalog = await (
    await page.request.get("http://localhost:4200/admin/v1/catalog")
  ).json();
  const agent = catalog.items["platform.default"];
  const links = (ids: string[]) =>
    ids.map((id) => {
      const { name, description, content } = catalog.items[id];
      return { id, name, description, content };
    });
  await page.addInitScript(
    ({ key, content }) => localStorage.setItem(key, content),
    {
      key: "studio.draft.v1." + catalog.revision + "." + agent.id,
      content: JSON.stringify({
        revision: catalog.revision,
        model: agent.model,
        content: "Ancien brouillon",
        prompts: links(agent.prompts),
        skills: links(agent.skills),
      }),
    },
  );
  await page.goto("http://localhost:4200/#brouillons");
  await expect(page.locator(".draft-row")).toHaveCount(1);
  await page.getByRole("button", { name: "Reprendre" }).click();
  await expect(page.getByLabel("Instructions de l’agent")).toHaveValue(
    "Ancien brouillon",
  );
});

test("Sur mobile on retrouve le second prompt modifié et le brouillon incomplet", async ({
  page,
}) => {
  await page.setViewportSize({ width: 375, height: 720 });
  await page.goto(
    "http://localhost:4200/#brouillons/platform.meeting-summary/prompts",
  );
  const picker = page.getByLabel("Prompt sélectionné");
  await picker.selectOption("shared.style");
  await page.getByLabel("Contenu de la ressource").fill("Nouveau style");
  await page.goto("http://localhost:4200/#brouillons/platform.default/skills");
  await page.getByLabel("Ajouter un skill").selectOption("new");
  await expect(
    page.getByRole("button", { name: "Tester le brouillon" }),
  ).toBeDisabled();
  await page
    .locator("nav")
    .getByRole("button", { name: "Mes brouillons" })
    .click();
  const rows = page.locator(".draft-row");
  await expect(rows).toHaveCount(2);
  await expect(rows.first()).toContainText("À compléter");
  await expect(
    rows.first().getByRole("button", { name: "Tester" }),
  ).toBeDisabled();
  await rows.last().getByRole("button", { name: "Reprendre" }).click();
  await expect(page.getByLabel("Contenu de la ressource")).toHaveValue(
    "Nouveau style",
  );
  await expect(picker).toHaveValue("shared.style");
  await expect(page.locator("main h2")).toHaveText("Style clair");
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBe(
    375,
  );
});
