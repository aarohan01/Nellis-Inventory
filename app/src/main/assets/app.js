"use strict";

(() => {
  const $ = id => document.getElementById(id);
  const source = window.NELLIS_SNAPSHOT;
  const storageKey = "nellis.inventory.import.v1";
  const native = location.protocol === "file:" && location.hash === "#android";
  const categories = [
    ["Resale", "Resale"], ["Unclassified", "Unclassified"],
    ["Personal", "Personal"], ["Exclude (friend)", "Friend"]
  ];
  const startDate = "2025-07-01";
  const dollars = new Intl.NumberFormat("en-US", {style: "currency", currency: "USD"});
  const dates = new Intl.DateTimeFormat("en-US", {month: "short", day: "numeric", year: "numeric", timeZone: "UTC"});
  const dateLabel = iso => dates.format(new Date(iso + "T00:00:00Z"));
  let category = "Resale";
  let editing = null;
  const host = window.NellisHost;
  const liveKey = "nellis.inventory.live.v1";
  let inventory = loadSnapshot();

  function loadSnapshot() {
    try {
      const cached = host && JSON.parse(localStorage.getItem(liveKey));
      if (cached && typeof cached.loaded === "string" && Array.isArray(cached.items)) {
        return {...cached, live:true, stale:true};
      }
      const saved = JSON.parse(localStorage.getItem(storageKey));
      if (saved && /^\d{4}-\d{2}-\d{2}$/.test(saved.asOf) && Array.isArray(saved.items) && saved.items.length) {
        return {asOf: saved.asOf, items: saved.items, imported: true};
      }
    } catch (_) {
      // A fresh install and malformed local copies both start from the bundled snapshot.
    }
    return {asOf: source.asOf, items: source.items, imported: false};
  }

  function element(tag, className, value) {
    const node = document.createElement(tag);
    if (className) node.className = className;
    if (value !== undefined) node.textContent = value;
    return node;
  }

  function currency(n) {
    return dollars.format(n / 100);
  }

  function notify(message, error = false) {
    const node = $("message");
    node.textContent = message;
    node.className = error ? "error" : "";
    node.hidden = false;
  }

  function setAmount(id, cents, signed = false) {
    const node = $(id);
    node.textContent = currency(cents);
    node.className = signed && cents < 0 ? "loss" : signed && cents > 0 ? "gain" : "";
  }

  function renderOverview() {
    const relevant = inventory.items.filter(item => item.date >= startDate);
    const resale = relevant.filter(item => item.purpose === "Resale");
    const personal = relevant.filter(item => item.purpose === "Personal");
    const proceeds = resale.reduce((total, item) => total + (item.status === "Sold" ? item.sold ?? 0 : 0), 0);
    const spent = resale.reduce((total, item) => total + item.cost, 0);
    const personalSpend = personal.reduce((total, item) => total + item.cost, 0);
    const realized = resale.reduce((total, item) => {
      if (inventory.live) return total + (item.profit ?? 0);
      if (item.status === "Written off") return total - Math.max(item.cost, 0);
      if (item.status === "Sold" && item.sold !== null) return total + item.sold - item.cost;
      return total;
    }, 0);
    $("source").textContent = inventory.live ? (inventory.stale ? "Saved Sheet snapshot · Last synced " : "Private Sheet · Last synced ") + inventory.loaded : (inventory.imported ? "CSV imported " : "Snapshot ") + dateLabel(inventory.asOf) + " · Offline";
    $("overview-count").textContent = resale.length + " resale lots";
    setAmount("cash", proceeds - spent, true);
    setAmount("after", proceeds - spent - personalSpend, true);
    setAmount("spent", spent);
    setAmount("sales", proceeds);
    setAmount("realized", realized, true);
  }

  function renderCategories() {
    const bar = $("categories");
    const counts = new Map();
    for (const item of inventory.items) counts.set(item.purpose, (counts.get(item.purpose) ?? 0) + 1);
    for (const [purpose, label] of categories) {
      const button = element("button", "", label + " " + (counts.get(purpose) ?? 0));
      button.type = "button";
      button.dataset.category = purpose;
      button.setAttribute("aria-pressed", String(purpose === category));
      button.addEventListener("click", () => {
        category = purpose;
        for (const chip of bar.children) chip.setAttribute("aria-pressed", String(chip.dataset.category === purpose));
        renderList();
      });
      bar.append(button);
    }
  }

  const itemOrder = {
    recent: (a, b) => b.date.localeCompare(a.date),
    oldest: (a, b) => a.date.localeCompare(b.date),
    netHigh: (a, b) => b.cost - a.cost,
    netLow: (a, b) => a.cost - b.cost,
    paidHigh: (a, b) => b.paid - a.paid,
    paidLow: (a, b) => a.paid - b.paid
  };

  function renderList() {
    const order = $("sort").value;
    const items = inventory.items.filter(item => item.purpose === category);
    items.sort((a, b) => itemOrder[order](a, b) || b.date.localeCompare(a.date) || a.name.localeCompare(b.name));
    $("item-count").textContent = items.length + (items.length === 1 ? " lot" : " lots");
    const list = $("items");
    const fragment = document.createDocumentFragment();
    for (const item of items) {
      const li = element("li", "item");
      li.dataset.cost = item.cost;
      li.dataset.paid = item.paid;
      li.dataset.date = item.date;
      const placeholder = () => element("div", "no-photo", "No photo");
      if (/^photos\/[0-9a-f]{24}\.(?:jpg|png|webp)$/.test(item.photo ?? "")) {
        const pic = element("img", "photo");
        pic.alt = "";
        pic.loading = "lazy";
        pic.addEventListener("error", () => pic.replaceWith(placeholder()), {once: true});
        pic.src = item.photo;
        li.append(pic);
      } else {
        li.append(placeholder());
      }
      const detail = element("div");
      detail.append(element("h3", "", item.name));
      const parts = [dateLabel(item.date)];
      if (item.status !== "Unknown") parts.push(item.status);
      if (item.refund > 0) parts.push(currency(item.refund) + " refunded");
      detail.append(element("p", "item-details", parts.join(" · ")));
      if (inventory.live && item.key) {
        const edit = element("button","edit-item","Edit lot");
        edit.type="button";
        edit.addEventListener("click",()=>host.open(item.key));
        detail.append(edit);
      }
      const cost = element("div", "item-value");
      const showPaid = order.startsWith("paid");
      cost.append(element("strong", "", currency(showPaid ? item.paid : item.cost)),
        element("small", "", showPaid ? "Total paid" : "Net cost"));
      li.append(detail, cost);
      fragment.append(li);
    }
    if (!items.length) fragment.append(element("li", "empty", "No lots in this category."));
    list.replaceChildren(fragment);
  }

  function render() {
    $("categories").replaceChildren();
    renderOverview();
    renderCategories();
    renderList();
  }

  function readCsv(text) {
    if (!text || text.length > 2 * 1024 * 1024) throw new Error("Choose a Purchases CSV under 2 MB.");
    const rows = [];
    let row = [], field = "", quoted = false, closed = false;
    function endField() {
      row.push(field);
      field = "";
      closed = false;
    }
    for (let i = text.charCodeAt(0) === 0xfeff ? 1 : 0; i < text.length; i++) {
      const ch = text[i];
      if (quoted) {
        if (ch !== '"') field += ch;
        else if (text[i + 1] === '"') { field += '"'; i++; }
        else { quoted = false; closed = true; }
      } else if (ch === ",") {
        endField();
      } else if (ch === "\r" || ch === "\n") {
        if (ch === "\r" && text[i + 1] === "\n") i++;
        endField();
        rows.push(row);
        row = [];
      } else if (ch === '"' && field === "" && !closed) {
        quoted = true;
      } else if (closed && ch !== " " && ch !== "\t") {
        throw new Error("A quoted CSV field has an unexpected character.");
      } else if (ch === '"') {
        throw new Error("A CSV field contains an unexpected quote.");
      } else if (!closed) {
        field += ch;
      }
    }
    if (quoted) throw new Error("A quoted CSV field is unfinished.");
    if (row.length || field || closed) { endField(); rows.push(row); }
    return rows;
  }

  function cents(text, optional = false) {
    let value = text.trim().replace(/[−–]/g, "-").replace(/[$, ]/g, "");
    if (!value && optional) return null;
    if (/^\(.+\)$/.test(value)) value = "-" + value.slice(1, -1);
    if (!/^-?\d+(?:\.\d{1,2})?$/.test(value)) throw new Error("A dollar amount is invalid.");
    const amount = Math.round(Number(value) * 100);
    if (!Number.isSafeInteger(amount) || Math.abs(amount) >= 1e10) throw new Error("A dollar amount is out of range.");
    return amount;
  }

  function isoDate(raw) {
    if (/^\d{5}$/.test(raw)) return new Date(Date.UTC(1899, 11, 30) + Number(raw) * 86400000).toISOString().slice(0, 10);
    let iso = raw;
    const slash = raw.match(/^(\d{1,2})\/(\d{1,2})\/(\d{4})$/);
    if (slash) iso = slash[3] + "-" + slash[1].padStart(2, "0") + "-" + slash[2].padStart(2, "0");
    if (/^[A-Za-z]{3,9}\s\d{1,2},\s\d{4}$/.test(raw)) {
      const t = Date.parse(raw + " UTC");
      if (Number.isFinite(t)) iso = new Date(t).toISOString().slice(0, 10);
    }
    if (!/^\d{4}-\d{2}-\d{2}$/.test(iso)) throw new Error("A paid date is invalid.");
    const date = new Date(iso + "T00:00:00Z");
    if (!Number.isFinite(+date) || date.toISOString().slice(0, 10) !== iso) throw new Error("A paid date is invalid.");
    return iso;
  }

  function localPhoto(value) {
    try {
      const url = new URL(value);
      if (url.protocol === "https:" && ["m.media-amazon.com","images-na.ssl-images-amazon.com"].includes(url.hostname)) {
        return source.photoIndex[url.pathname] ?? null;
      }
    } catch (_) {
      // A missing or unsupported photo uses the normal list placeholder.
    }
    return null;
  }

  function parsePurchases(text) {
    const rows = readCsv(text);
    const required = ["date paid","item","purpose","sale status","total paid","sold price","linked refunds","net cost"];
    const names = row => row.map(field => field.trim().toLowerCase());
    const headerIndex = rows.findIndex(row => required.every(key => names(row).includes(key)));
    if (headerIndex < 0) throw new Error("Export the Purchases tab as CSV and choose that file.");
    const header = names(rows[headerIndex]);
    const index = new Map(header.map((name, i) => [name, i]));
    const result = [], keys = new Set();
    for (const [i, row] of rows.slice(headerIndex + 1).entries()) {
      const get = key => (row[index.get(key)] ?? "").trim();
      const date = get("date paid"), name = get("item");
      if (!date && (!name || /^visible totals$/i.test(name))) continue;
      try {
        if (!date || !name) throw new Error("Item or paid date is missing.");
        const purpose = get("purpose") || "Unclassified";
        if (!categories.some(([key]) => key === purpose)) throw new Error("Purchase category is unknown.");
        const paid = cents(get("total paid"));
        const refund = cents(get("linked refunds"), true) ?? 0;
        const cost = cents(get("net cost"));
        if (paid - refund !== cost) throw new Error("Total paid minus refunds does not match net cost.");
        const receipt = get("receipt #"), lot = get("nellis lot #");
        if (receipt && lot) {
          const key = receipt + ":" + lot;
          if (keys.has(key)) throw new Error("A receipt lot is duplicated.");
          keys.add(key);
        }
        result.push({
          date: isoDate(date), name, purpose, status: get("sale status") || "Unknown",
          paid, sold: cents(get("sold price"), true), refund, cost,
          photo: localPhoto(get("product photo url"))
        });
      } catch (problem) {
        throw new Error("Row " + (headerIndex + i + 2) + ". " + problem.message);
      }
    }
    if (!result.length) throw new Error("The CSV has no paid lots.");
    return result;
  }

  window.nellisImportError = message => notify(message, true);
  window.nellisImportCsv = (text, asOf) => {
    try {
      const items = parsePurchases(text);
      const updated = {asOf: isoDate(asOf), items, imported: true};
      localStorage.setItem(storageKey, JSON.stringify(updated));
      inventory = updated;
      category = "Resale";
      render();
      notify("Imported " + items.length + " lots. The local copy is ready.");
      return true;
    } catch (problem) {
      const message = problem.name === "SecurityError" || problem.name === "QuotaExceededError"
        ? "Local storage was unavailable. Your previous snapshot is still open."
        : problem.message;
      notify(message, true);
      return false;
    }
  };

  $("sort").addEventListener("change", renderList);
  $("import").addEventListener("click",()=>{
    if(!host){notify("Open the installed Android app to connect.",true);return;}
    notify("Connecting to Google Sheets…");
    host.connect();
  });
  $("sheet").addEventListener("click",event=>{
    event.preventDefault();if(host)host.sheet();
  });
  const dialog=$("editor");
  function select(id, vals, current) {
    const e=$(id); e.replaceChildren(...vals.map(value=>{
      const option=element("option","",value);option.value=value;return option;
    }));
    e.value=current;
  }
  $("close-editor").onclick=()=>{editing=null;dialog.close();};
  $("edit-form").onsubmit=event=>{
    event.preventDefault();
    if(!editing||!host)return;
    $("save").disabled=true;
    $("edit-error").textContent="Saving and checking the Sheet…";
    host.save(editing,JSON.stringify({purpose:$("edit-purpose").value,status:$("edit-status").value,price:$("edit-price").value,notes:$("edit-notes").value}));
  };
  window.editorEvent=(kind,data)=>{
    if(kind==="rows"||kind==="saved"){
      if(kind==="saved"){
        if(dialog.open)dialog.close();
        editing=null;
      }
      inventory={live:true,loaded:new Date().toLocaleString(),items:data.map(item=>({...item,photo:localPhoto(item.image)}))};
      try { localStorage.setItem(liveKey, JSON.stringify(inventory)); } catch (_) {}
      $("import").textContent="Refresh Sheet";
      render();
      notify(kind==="saved"?"Verified in Google Sheets.":"Loaded "+data.length+" lots from the private Sheet.");
    } else if(kind==="refreshError"){
      inventory.stale=true;
      render();
      notify("Refresh unavailable. Showing the last snapshot. "+data,true);
    } else if(kind==="edit"){
      editing=data.key;
      $("edit-title").textContent=data.name;
      $("edit-info").textContent="Net cost "+currency(data.cost)+" · Receipt/lot "+data.key;
      select("edit-purpose",data.purposes,data.purpose);
      select("edit-status",data.statuses,data.status);
      $("edit-price").value=data.sold===null?"":(data.sold/100).toFixed(2);
      $("edit-notes").value=data.notes;
      $("save").disabled=false;
      $("edit-error").textContent="";
      if(!dialog.open)dialog.showModal();
    } else if(kind==="error"){
      editing=null;
      if(dialog.open){
        $("edit-error").textContent=data;
        $("save").disabled=true;
      } else notify(data,true);
    }
  };
  if(inventory.live) $("import").textContent="Refresh Sheet";
  render();
})();
