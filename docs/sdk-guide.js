(() => {
  "use strict";
  const byId = id => document.getElementById(id);
  const menu = byId("menu");
  const search = byId("search");
  const results = byId("results");
  const contents = byId("contents");
  const sections = Array.from(document.querySelectorAll("main section"));
  const links = Array.from(contents.querySelectorAll("a"));

  const theme = byId("theme");
  function applyTheme(dark) {
    document.documentElement.dataset.theme = dark ? "dark" : "light";
    theme.textContent = dark ? "Light mode" : "Dark mode";
  }
  applyTheme(matchMedia("(prefers-color-scheme: dark)").matches);
  theme.hidden = false;
  theme.addEventListener("click", () => applyTheme(document.documentElement.dataset.theme !== "dark"));

  const commands = Array.from(document.querySelectorAll("code[data-command]"));
  const switches = document.querySelectorAll("[data-os]");
  function setPlatform(os) {
    for (const button of switches) button.setAttribute("aria-pressed", String(button.dataset.os === os));
    for (const code of commands) {
      code.textContent = code.textContent.replace(/^(\.\/mvnw|\.\\mvnw\.cmd)\b/, os === "windows" ? ".\\mvnw.cmd" : "./mvnw");
    }
  }
  setPlatform(/Win/i.test(navigator.userAgentData?.platform || navigator.platform) ? "windows" : "unix");
  for (const button of switches) button.addEventListener("click", () => setPlatform(button.dataset.os));
  document.querySelector(".switch").hidden = false;

  // Index prose before adding button labels. Link directly to matching disclosures.
  const normalize = value => value.toLowerCase().replace(/\s+/g, " ").trim();
  const index = [];
  for (const section of sections) {
    const body = section.cloneNode(true);
    body.querySelectorAll("details[id]").forEach(node => node.remove());
    const link = links.find(item => item.hash === "#" + section.id);
    index.push({id: section.id, title: link.textContent, text: normalize(link.textContent + " " + body.textContent)});
    for (const detail of section.querySelectorAll("details[id]")) {
      index.push({id: detail.id, title: detail.querySelector("summary").textContent, text: normalize(detail.textContent)});
    }
  }

  function updateSearch() {
    const query = normalize(search.value);
    results.replaceChildren();
    contents.hidden = Boolean(query);
    const words = query.split(" ");
    if (query) {
      for (const entry of index) {
        if (!words.every(word => entry.text.includes(word))) continue;
        const link = document.createElement("a");
        link.href = "#" + entry.id;
        link.textContent = entry.title;
        results.append(link);
      }
    }
    const count = results.childElementCount;
    byId("matches").textContent = query ? (count ? count + (count === 1 ? " result" : " results") : "No results. Try a shorter term.") : "";
  }
  function resetSearch() {
    search.value = "";
    updateSearch();
  }
  menu.hidden = false;
  byId("finder").hidden = false;
  menu.addEventListener("click", () => {
    menu.setAttribute("aria-expanded", String(menu.getAttribute("aria-expanded") !== "true"));
  });
  search.addEventListener("input", updateSearch);
  search.addEventListener("keydown", event => {
    if (event.key === "Escape") resetSearch();
    if (event.key === "Enter") results.querySelector("a")?.click();
  });

  function reveal(hash) {
    const target = byId(hash.slice(1));
    if (target?.matches("details")) target.open = true;
  }
  document.addEventListener("click", event => {
    const link = event.target.closest('a[href^="#"]');
    if (!link || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
    reveal(link.hash);
    if (link.closest("#navigation")) {
      menu.setAttribute("aria-expanded", "false");
      // Let the browser follow the link before removing search results.
      if (search.value) requestAnimationFrame(resetSearch);
    }
  });
  window.addEventListener("hashchange", () => reveal(location.hash));
  reveal(location.hash);

  let current;
  function showCurrentSection() {
    const section = sections.find(item => item.getBoundingClientRect().bottom > 130) || sections[sections.length - 1];
    if (section !== current) {
      current = section;
      for (const link of links) {
        if (link.hash === "#" + current.id) link.setAttribute("aria-current", "location");
        else link.removeAttribute("aria-current");
      }
    }
  }
  window.addEventListener("scroll", showCurrentSection, {passive: true});
  showCurrentSection();

  for (const code of document.querySelectorAll("pre code")) {
    const button = document.createElement("button");
    button.className = "copy";
    button.textContent = "Copy";
    button.setAttribute("aria-live", "polite");
    const status = document.createElement("span");
    status.className = "copy-status";
    status.setAttribute("role", "status");
    code.after(button, status);
    let timer;
    button.addEventListener("click", async () => {
      clearTimeout(timer);
      status.textContent = "";
      try {
        await navigator.clipboard.writeText(code.textContent);
        button.textContent = "Copied";
      } catch {
        button.textContent = "Copy";
        const selection = window.getSelection();
        selection.selectAllChildren(code);
        status.textContent = "Text selected. Copy manually with Ctrl+C or ⌘C.";
      }
      timer = setTimeout(() => {
        button.textContent = "Copy";
        status.textContent = "";
      }, 4500);
    });
  }
})();
