// @vitest-environment jsdom
import assert from "node:assert/strict";
import { cleanup, render } from "@testing-library/react";
import { createElement } from "react";
import { afterEach, test } from "vitest";
import { SupportLink } from "@/components/support-link";
import { CONTACT_EMAIL } from "@/lib/legal/operator";

afterEach(() => {
  cleanup();
});

test("the support link shows the operator's contact address and mails it, without signing in", () => {
  const { container } = render(createElement(SupportLink));
  const link = container.querySelector("a");
  assert.ok(link);
  assert.equal(link.getAttribute("href"), `mailto:${CONTACT_EMAIL}`);
  assert.equal(link.textContent, CONTACT_EMAIL);
});
