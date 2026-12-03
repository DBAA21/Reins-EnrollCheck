(function () {
  "use strict";
  var REMASK_MS = 60000;

  // Tabs (ARIA tabs pattern): arrow keys, Home and End move between tabs.
  var tabs = Array.prototype.slice.call(document.querySelectorAll('[role="tab"]'));
  function select(tab, focus) {
    tabs.forEach(function (t) {
      var on = t === tab;
      t.setAttribute("aria-selected", String(on));
      t.tabIndex = on ? 0 : -1;
      document.getElementById(t.getAttribute("aria-controls")).hidden = !on;
    });
    if (focus) { tab.focus(); }
  }
  tabs.forEach(function (t, i) {
    t.addEventListener("click", function () { select(t, false); });
    t.addEventListener("keydown", function (e) {
      var j = null;
      if (e.key === "ArrowRight") { j = (i + 1) % tabs.length; }
      else if (e.key === "ArrowLeft") { j = (i - 1 + tabs.length) % tabs.length; }
      else if (e.key === "Home") { j = 0; }
      else if (e.key === "End") { j = tabs.length - 1; }
      if (j !== null) { e.preventDefault(); select(tabs[j], true); }
    });
  });
  if (tabs.length) { select(tabs[0], false); }

  // Side panel: pushes the page at >= 1280px, a modal dialog with the scrim below.
  var panel = document.getElementById("side-panel");
  var scrim = document.querySelector(".scrim");
  var title = document.getElementById("panel-title");
  var body = document.getElementById("panel-body");
  var opener = null;
  var wide = window.matchMedia("(min-width: 1280px)");
  var main = document.getElementById("main");
  var header = document.querySelector(".app-header");
  function isModal() { return !wide.matches; }
  // Role, aria-modal, scrim and the inert background follow the current width, also after a resize.
  function applyMode() {
    if (panel.hidden) { return; }
    var modal = isModal();
    panel.setAttribute("role", modal ? "dialog" : "complementary");
    if (modal) { panel.setAttribute("aria-modal", "true"); } else { panel.removeAttribute("aria-modal"); }
    scrim.hidden = !modal;
    main.inert = modal;
    header.inert = modal;
  }
  if (wide.addEventListener) { wide.addEventListener("change", applyMode); }
  function openPanel(btn) {
    var tpl = document.getElementById(btn.getAttribute("data-passage"));
    title.textContent = btn.getAttribute("data-title");
    body.replaceChildren(tpl.content.cloneNode(true));
    opener = btn;
    panel.hidden = false;
    applyMode();
    document.body.classList.add("panel-open");
    title.focus();
  }
  function closePanel() {
    if (panel.hidden) { return; }
    panel.hidden = true;
    scrim.hidden = true;
    main.inert = false;
    header.inert = false;
    document.body.classList.remove("panel-open");
    if (opener) { opener.focus(); }
    opener = null;
  }
  Array.prototype.forEach.call(document.querySelectorAll("[data-passage]"), function (b) {
    b.addEventListener("click", function () { openPanel(b); });
  });
  document.getElementById("panel-close").addEventListener("click", closePanel);
  scrim.addEventListener("click", closePanel);
  document.addEventListener("keydown", function (e) {
    if (e.key === "Escape") { closePanel(); return; }
    if (e.key === "Tab" && !panel.hidden && isModal()) {
      var f = Array.prototype.slice.call(panel.querySelectorAll('button, a[href], [tabindex]:not([tabindex="-1"])'));
      if (!f.length) { return; }
      var first = f[0], last = f[f.length - 1];
      if (e.shiftKey && (document.activeElement === first || document.activeElement === title)) {
        e.preventDefault(); last.focus();
      } else if (!e.shiftKey && document.activeElement === last) {
        e.preventDefault(); first.focus();
      }
    }
  });

  // Evidence is hidden by default; a reveal covers one finding and hides again after 60 seconds.
  Array.prototype.forEach.call(document.querySelectorAll(".reveal"), function (b) {
    var target = document.getElementById(b.getAttribute("aria-controls"));
    var masked = b.parentNode.querySelector(".masked");
    var label = b.querySelector(".reveal-label");
    var showIcon = b.querySelector(".icon-show");
    var hideIcon = b.querySelector(".icon-hide");
    var timer = null;
    function set(on) {
      target.hidden = !on;
      masked.hidden = on;
      b.setAttribute("aria-expanded", String(on));
      label.textContent = on ? "Hide evidence" : "Show evidence";
      showIcon.hidden = on;
      hideIcon.hidden = !on;
      clearTimeout(timer);
      if (on) { timer = setTimeout(function () { set(false); }, REMASK_MS); }
    }
    b.addEventListener("click", function () { set(target.hidden); });
  });

  // Technical details with raw payloads close again after 60 seconds.
  Array.prototype.forEach.call(document.querySelectorAll("details[data-sensitive]"), function (d) {
    var timer = null;
    d.addEventListener("toggle", function () {
      clearTimeout(timer);
      if (d.open) { timer = setTimeout(function () { d.open = false; }, REMASK_MS); }
    });
  });

  // Oldest first by default; the toggle reverses the list.
  var sort = document.getElementById("audit-sort");
  if (sort) {
    var list = document.getElementById("audit-list");
    sort.addEventListener("click", function () {
      var newest = sort.getAttribute("aria-pressed") !== "true";
      Array.prototype.slice.call(list.children).reverse().forEach(function (li) { list.appendChild(li); });
      sort.setAttribute("aria-pressed", String(newest));
      sort.querySelector("span").textContent = newest ? "Show oldest first" : "Show newest first";
    });
  }

  // Copy a raw payload.
  Array.prototype.forEach.call(document.querySelectorAll(".copy"), function (b) {
    b.addEventListener("click", function () {
      var text = b.parentNode.querySelector("code").textContent;
      var span = b.querySelector("span");
      if (!navigator.clipboard) { return; }
      navigator.clipboard.writeText(text).then(function () {
        span.textContent = "Copied";
        setTimeout(function () { span.textContent = "Copy"; }, 2000);
      }, function () {});
    });
  });
})();
