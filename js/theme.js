/*
 * Light/dark toggle. The initial theme is applied by an inline script in
 * index.html (before first paint); keep THEME_KEY in sync with it.
 */
const THEME_KEY = "swp.theme";

export function initThemeToggle() {
  const themeBtn = document.getElementById("theme-toggle");
  const root = document.documentElement;

  function syncButton() {
    const dark = root.dataset.theme === "dark";
    themeBtn.textContent = dark ? "☀" : "☾";
    themeBtn.title = dark ? "Switch to light mode" : "Switch to dark mode";
  }

  themeBtn.addEventListener("click", () => {
    root.dataset.theme = root.dataset.theme === "dark" ? "light" : "dark";
    localStorage.setItem(THEME_KEY, root.dataset.theme);
    syncButton();
  });

  syncButton();
}
