import { expect, test } from "@playwright/test";

test("Discuter ouvre le bon agent et garde chaque fil séparé", async ({
  page,
}) => {
  const calls: { path: string; input: string }[] = [];
  // Intercepter tous les appels de modèle, même avec une clé locale configurée.
  await page.route("**/api/**", (route) => {
    const req = route.request();
    calls.push({
      path: new URL(req.url()).pathname,
      input: req.postDataJSON().input,
    });
    return route.fulfill({
      json: { output: "Réponse de test", simulated: false },
    });
  });
  await page.route("**/admin/v1/status", (route) =>
    route.fulfill({ json: { simulated: false } }),
  );
  await page.goto("http://localhost:4200/");
  const buttons = page.getByRole("button", { name: /^Discuter avec/ });
  await expect(buttons).toHaveCount(5);
  const dialog = page.getByRole("dialog");
  for (const button of await buttons.all()) {
    const name = (await button.getAttribute("aria-label"))!.slice(
      "Discuter avec ".length,
    );
    await button.click();
    await expect(dialog.getByRole("heading")).toHaveText(name);
    await page.keyboard.press("Escape");
  }
  await page.getByRole("button", { name: "Liste", exact: true }).click();
  await page.getByRole("button", { name: "Discuter avec Traducteur" }).click();
  await expect(dialog.getByText(/OpenAI/)).toBeVisible();
  const field = dialog.getByRole("textbox");
  await field.fill("Bonjour");
  await field.press("Enter");
  await expect(dialog.getByText("Réponse de test")).toBeVisible();
  expect(calls[0]).toEqual({
    path: "/api/v1/agents/platform.translator/invoke",
    input: "Bonjour",
  });
  await page.keyboard.press("Escape");

  await page.getByRole("button", { name: "Rédacteur", exact: true }).click();
  await page.getByRole("button", { name: "Discuter", exact: true }).click();
  await expect(dialog.getByRole("heading")).toHaveText("Rédacteur");
  await expect(dialog.getByText("Bonjour")).toHaveCount(0);
  await page.keyboard.press("Escape");
  await page
    .locator("nav")
    .getByRole("button", { name: "Agents", exact: true })
    .click();

  await page.setViewportSize({ width: 375, height: 720 });
  await page.getByRole("button", { name: "Discuter avec Traducteur" }).click();
  await expect(dialog.getByText("Bonjour")).toBeVisible();
  await field.fill("En espagnol");
  await dialog.getByRole("button", { name: "Envoyer" }).click();
  await expect(dialog.getByText("Réponse de test")).toHaveCount(2);
  expect(calls[1].input).toContain("Bonjour");
  await dialog.getByRole("button", { name: "Nouvelle discussion" }).click();
  await expect(dialog.getByText("Bonjour")).toHaveCount(0);
  await page.keyboard.press("Escape");
  for (const name of ["Skills", "Prompts"]) {
    await page.getByRole("button", { name, exact: true }).click();
    await expect(buttons).toHaveCount(0);
  }
});

test("Le passage à OpenAI exige un nouvel envoi et exclut le contexte simulé", async ({
  page,
}) => {
  let simulated = true;
  const inputs: string[] = [];
  await page.route("**/admin/v1/status", (route) =>
    route.fulfill({ json: { simulated } }),
  );
  await page.route("**/api/**", (route) => {
    inputs.push(route.request().postDataJSON().input);
    return route.fulfill({ json: { simulated, output: "Test" } });
  });
  await page.goto("http://localhost:4200/");
  await page
    .getByRole("button", { name: "Discuter avec Assistant général" })
    .click();
  const dialog = page.getByRole("dialog");
  await expect(dialog.getByText("Simulation locale")).toBeVisible();
  const field = dialog.getByRole("textbox");
  await field.fill("Exemple local");
  await field.press("Enter");
  await expect(dialog.getByText("Test", { exact: true })).toBeVisible();
  simulated = false;
  await field.fill("Nouvelle question");
  await field.press("Enter");
  await expect(dialog.getByRole("alert")).toBeVisible();
  expect(inputs).toEqual(["Exemple local"]);
  await field.press("Enter");
  await expect(dialog.getByText("Test", { exact: true })).toHaveCount(2);
  expect(inputs).toEqual(["Exemple local", "Nouvelle question"]);
});
