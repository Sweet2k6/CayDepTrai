/* VietGo — hiệu ứng động (phong cảnh, màn hình chờ, thẻ nghiêng) & nút gạt vé khứ hồi */
(function () {
  "use strict";

  var reduceMotion = window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  var finePointer = window.matchMedia && window.matchMedia("(hover: hover) and (pointer: fine)").matches;

  function $(sel, root) { return (root || document).querySelector(sel); }
  function $$(sel, root) { return Array.prototype.slice.call((root || document).querySelectorAll(sel)); }
  function money(n) { return window.VG && VG.money ? VG.money(n) : String(n); }

  /* ------------------------------------------------------------------
     Nút gạt Một chiều / Khứ hồi: bật/tắt ô "Ngày về"
     ------------------------------------------------------------------ */
  function addDays(iso, n) {
    var m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(iso || "");
    if (!m) return "";
    var d = new Date(+m[1], +m[2] - 1, +m[3] + n);
    var p = function (x) { return (x < 10 ? "0" : "") + x; };
    return d.getFullYear() + "-" + p(d.getMonth() + 1) + "-" + p(d.getDate());
  }
  $$("form").forEach(function (form) {
    var round = $('[data-trip-mode="round"]', form);
    var field = $("[data-return-field]", form);
    if (!round || !field) return;
    var input = $("input", field);
    var depart = $("[data-depart-date]", form);
    function sync() {
      var on = round.checked;
      field.classList.toggle("is-off", !on);
      input.disabled = !on;
      input.required = on;
      if (!on) return;
      if (depart && depart.value) {
        input.min = depart.value;
        if (!input.value || input.value < depart.value) {
          var v = addDays(depart.value, 2);
          if (input.max && v > input.max) v = input.max;
          input.value = v;
        }
      }
    }
    $$("[data-trip-mode]", form).forEach(function (r) { r.addEventListener("change", sync); });
    if (depart) depart.addEventListener("change", sync);
    sync();
  });

  /* ------------------------------------------------------------------
     Màn hình chờ khi tìm chuyến (form tìm kiếm, dải chọn ngày)
     ------------------------------------------------------------------ */
  var loader = null;
  function fmtDate(iso) {
    var m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(iso || "");
    return m ? m[3] + "/" + m[2] + "/" + m[1] : "";
  }
  function showLoader(kind, route) {
    if (loader) return;
    loader = document.createElement("div");
    loader.className = "search-loader";
    loader.setAttribute("data-kind", kind);
    loader.setAttribute("role", "status");
    loader.setAttribute("aria-live", "polite");
    var icon = kind === "bus" ? "bi-bus-front-fill" : "bi-train-front-fill";
    var what = kind === "bus" ? "chuyến xe" : "chuyến tàu";
    var sk = "";
    for (var i = 0; i < 3; i++) {
      sk += '<div class="sk-card" style="animation-delay:' + (i * 0.08) + 's"><div><div class="sk-line w40"></div>' +
        '<div class="sk-line tall w80"></div><div class="sk-line w60"></div></div><div><div class="sk-line tall"></div><div class="sk-line"></div></div></div>';
    }
    loader.innerHTML =
      '<div class="sl-card"><div class="sl-scene" aria-hidden="true"><div class="sl-hills"></div><div class="sl-track"></div>' +
      '<i class="bi ' + icon + ' sl-veh"></i></div>' +
      '<div class="sl-title">Đang tìm ' + what + ' phù hợp<span class="dots"></span></div>' +
      '<div class="sl-sub"></div><div class="sl-skel" aria-hidden="true">' + sk + "</div></div>";
    $(".sl-sub", loader).textContent = route || "";
    document.body.appendChild(loader);
  }
  function hideLoader() { if (loader) { loader.remove(); loader = null; } }
  window.addEventListener("pageshow", hideLoader);

  function kindOf(el) {
    var k = el.closest("[data-kind]");
    return k ? k.getAttribute("data-kind") : "train";
  }
  function selText(form, name) {
    var el = form.querySelector('[name="' + name + '"]');
    return el ? el.value : "";
  }
  $$("form[data-search-form], form.search-pane").forEach(function (form) {
    form.addEventListener("submit", function (e) {
      /* để các kiểm tra khác (vd. điểm đi = điểm đến) chặn trước */
      setTimeout(function () {
        if (e.defaultPrevented || !form.checkValidity()) return;
        var route = selText(form, "from") + " → " + selText(form, "to") + " · " + fmtDate(selText(form, "date"));
        showLoader(form.getAttribute("data-kind") || kindOf(form), route);
      }, 0);
    });
  });
  document.addEventListener("click", function (e) {
    var a = e.target.closest && e.target.closest("a.date-chip, .route-tile, .empty-state a.pill");
    if (!a || e.defaultPrevented || e.button !== 0 || e.metaKey || e.ctrlKey || e.shiftKey) return;
    var small = $("strong", a);
    showLoader(a.getAttribute("data-kind") || kindOf(a), small ? "Ngày " + small.textContent : "");
  });

  /* ------------------------------------------------------------------
     Thẻ nghiêng theo chuột + ánh sáng phản chiếu
     ------------------------------------------------------------------ */
  if (finePointer && !reduceMotion) {
    $$(".trip-ticket, .route-tile, .split-card").forEach(function (card) {
      card.setAttribute("data-tilt", "");
      if (card.parentElement) card.parentElement.style.perspective = "1100px";
      var glare = document.createElement("span");
      glare.className = "tilt-glare";
      glare.setAttribute("aria-hidden", "true");
      card.appendChild(glare);
      var max = card.classList.contains("trip-ticket") ? 2.2 : 5;
      var raf = 0;
      card.addEventListener("pointermove", function (e) {
        if (raf) return;
        raf = requestAnimationFrame(function () {
          raf = 0;
          var r = card.getBoundingClientRect();
          var x = (e.clientX - r.left) / r.width - 0.5;
          var y = (e.clientY - r.top) / r.height - 0.5;
          card.classList.add("tilting");
          card.style.setProperty("--tx", (x * 2).toFixed(3));
          card.style.setProperty("--ty", (-y * 2).toFixed(3));
          card.style.setProperty("--ta", (Math.min(1, Math.hypot(x, y) * 2) * max).toFixed(2) + "deg");
          card.style.setProperty("--gx", ((x + 0.5) * 100).toFixed(1) + "%");
          card.style.setProperty("--gy", ((y + 0.5) * 100).toFixed(1) + "%");
        });
      });
      card.addEventListener("pointerleave", function () {
        card.classList.remove("tilting");
        card.style.setProperty("--ta", "0deg");
      });
    });
  }

  /* ------------------------------------------------------------------
     Số tiền chạy lên khi xuất hiện: <span data-count-to="1234000">
     ------------------------------------------------------------------ */
  $$("[data-count-to]").forEach(function (el) {
    var to = Number(el.getAttribute("data-count-to")) || 0;
    if (reduceMotion || !to) return;
    var start = null, dur = 1100;
    el.textContent = money(0);
    function step(ts) {
      if (!start) start = ts;
      var p = Math.min(1, (ts - start) / dur);
      var eased = 1 - Math.pow(1 - p, 3);
      el.textContent = money(Math.round(to * eased / 1000) * 1000);
      if (p < 1) requestAnimationFrame(step);
      else { el.textContent = money(to); el.classList.add("count-flash"); }
    }
    setTimeout(function () { requestAnimationFrame(step); }, 350);
  });

  /* ------------------------------------------------------------------
     Phong cảnh trang chủ: parallax theo cuộn trang và theo chuột
     ------------------------------------------------------------------ */
  var land = $(".landscape");
  if (land && !reduceMotion) {
    var layers = $$("[data-depth]", land).map(function (el) {
      return { el: el, d: Number(el.getAttribute("data-depth")) || 0 };
    });
    var mx = 0, sy = 0, ticking = false;
    var paint = function () {
      ticking = false;
      layers.forEach(function (l) {
        l.el.style.setProperty("--py", (sy * l.d).toFixed(1) + "px");
        l.el.style.setProperty("--px", (mx * l.d * 40).toFixed(1) + "px");
      });
    };
    var queue = function () { if (!ticking) { ticking = true; requestAnimationFrame(paint); } };
    window.addEventListener("scroll", function () {
      var y = window.scrollY;
      if (y > window.innerHeight * 1.2) return;
      sy = y; queue();
    }, { passive: true });
    if (finePointer) {
      land.parentElement.addEventListener("pointermove", function (e) {
        mx = e.clientX / window.innerWidth - 0.5; queue();
      });
    }
  }
})();
