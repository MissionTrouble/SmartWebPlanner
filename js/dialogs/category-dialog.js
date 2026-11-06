/* Category manager dialog: rename, recolour, add and remove categories. */
import { CategoryStore, PASTELS } from "../store/categories.js";
import { CATEGORY_NAME_MAX } from "../model/validate.js";
import { newId } from "../util/ids.js";
import { userMessage } from "../util/errors.js";

export function createCategoryDialog() {
  const catDialog = document.getElementById("category-dialog");
  const catForm = document.getElementById("category-form");
  const catList = document.getElementById("category-list");
  const catError = document.getElementById("category-error");

  let draft = [];        // working copy edited by the dialog
  let pickerFor = null;  // id of the category whose swatch picker is open

  function open() {
    draft = CategoryStore.all();
    pickerFor = null;
    catError.hidden = true;
    renderRows();
    catDialog.showModal();
  }

  function nextPastel() {
    const used = new Set(draft.map(c => c.color.toLowerCase()));
    return PASTELS.find(p => !used.has(p)) ?? PASTELS[draft.length % PASTELS.length];
  }

  function renderRows() {
    catList.innerHTML = "";
    for (const cat of draft) {
      const row = document.createElement("li");
      row.className = "category-row";

      const swatchBtn = document.createElement("button");
      swatchBtn.type = "button";
      swatchBtn.className = "swatch-btn";
      swatchBtn.style.setProperty("--c", cat.color);
      swatchBtn.setAttribute("aria-label", `Change colour of ${cat.name || "category"}`);
      swatchBtn.setAttribute("aria-expanded", String(pickerFor === cat.id));
      swatchBtn.addEventListener("click", () => {
        pickerFor = pickerFor === cat.id ? null : cat.id;
        renderRows();
      });

      const name = document.createElement("input");
      name.type = "text";
      name.value = cat.name;
      name.maxLength = CATEGORY_NAME_MAX;
      name.placeholder = "Category name";
      name.setAttribute("aria-label", "Category name");
      name.addEventListener("input", () => { cat.name = name.value; });

      const del = document.createElement("button");
      del.type = "button";
      del.className = "tab tab-danger";
      del.textContent = "remove";
      del.disabled = draft.length === 1;
      del.title = del.disabled ? "At least one category is required" : "";
      del.addEventListener("click", () => {
        draft = draft.filter(c => c !== cat);
        renderRows();
      });

      row.append(swatchBtn, name, del);
      catList.appendChild(row);

      if (pickerFor === cat.id) catList.appendChild(buildSwatchPicker(cat, swatchBtn));
    }
  }

  /** Row of pastel presets plus a native picker for anything else. */
  function buildSwatchPicker(cat, swatchBtn) {
    const picker = document.createElement("li");
    picker.className = "swatch-picker";

    for (const color of PASTELS) {
      const sw = document.createElement("button");
      sw.type = "button";
      sw.className = "swatch";
      sw.style.setProperty("--c", color);
      sw.setAttribute("aria-label", color);
      sw.setAttribute("aria-pressed", String(color === cat.color.toLowerCase()));
      sw.addEventListener("click", () => {
        cat.color = color;
        pickerFor = null;
        renderRows();
      });
      picker.appendChild(sw);
    }

    const custom = document.createElement("label");
    custom.className = "swatch-custom";
    custom.textContent = "custom";
    const input = document.createElement("input");
    input.type = "color";
    input.value = cat.color;
    // Update live without re-rendering, so the native picker stays open.
    input.addEventListener("input", () => {
      cat.color = input.value;
      swatchBtn.style.setProperty("--c", cat.color);
    });
    custom.appendChild(input);
    picker.appendChild(custom);
    return picker;
  }

  document.getElementById("add-category-btn").addEventListener("click", () => {
    draft.push({ id: newId(), name: "", color: nextPastel() });
    pickerFor = null;
    renderRows();
    catList.querySelector(".category-row:last-of-type input").focus();
  });

  document.getElementById("category-cancel-btn").addEventListener("click", () => catDialog.close());

  catForm.addEventListener("submit", async e => {
    e.preventDefault();
    const buttons = catForm.querySelectorAll("button");
    buttons.forEach(b => { b.disabled = true; });
    try {
      const { movedCount, fallback } = await CategoryStore.previewReplace(draft);
      if (movedCount && !confirm(`${movedCount} entr${movedCount === 1 ? "y" : "ies"} in removed categories will move to "${fallback.name.trim()}". Continue?`)) return;
      await CategoryStore.replaceAll(draft);
      catDialog.close();
    } catch (err) {
      catError.textContent = userMessage(err, "save categories");
      catError.hidden = false;
    } finally {
      // Re-enable, then re-apply the "keep at least one" rule on remove buttons.
      buttons.forEach(b => { b.disabled = false; });
      renderRows();
    }
  });

  return { open };
}
