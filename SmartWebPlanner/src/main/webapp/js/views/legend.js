/* Category key above the calendar. */
import { CategoryStore } from "../store/categories.js";

export function createLegend() {
  const legendEl = document.getElementById("legend");

  function render() {
    legendEl.innerHTML = "";
    for (const cat of CategoryStore.all()) {
      const li = document.createElement("li");
      li.textContent = cat.name;
      li.style.setProperty("--c", cat.color);
      legendEl.appendChild(li);
    }
  }

  CategoryStore.on("change", render);
  render();
}
