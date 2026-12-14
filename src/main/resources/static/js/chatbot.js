/*
 * Tro ly VietGo – khung chat tu dong.
 * - Nut noi o goc phai moi trang (tru trang quan tri); trang /tro-giup nhung khung chat vao noi dung.
 * - Goi POST /api/chatbot kem CSRF token; lich su tin nhan luu sessionStorage de chuyen trang khong mat.
 * - Moi noi dung tu server deu duoc escape truoc khi chen vao DOM (chong XSS), chi ho tro **dam**, *nghieng*, xuong dong.
 */
(function () {
  'use strict';

  if (location.pathname.indexOf('/admin') === 0) return;

  var STORE_KEY = 'vietgo.chat.v1';
  var MAX_STORED = 60;
  var WELCOME = {
    from: 'bot',
    text: 'Xin chào 👋 Mình là **trợ lý tự động VietGo**. Bạn có thể hỏi về giá vé, giữ chỗ, hủy – hoàn tiền, ' +
      'hành lý... hoặc gõ thẳng hành trình, ví dụ *"tàu Hà Nội đi Huế ngày mai"*, mình tìm chuyến ngay.',
    suggestions: ['Tàu Hà Nội đi Đà Nẵng ngày mai', 'Xe Sài Gòn đi Đà Lạt cuối tuần', 'Hủy vé được hoàn bao nhiêu?',
      'Trẻ em đi tàu giảm bao nhiêu?']
  };

  var embed = document.getElementById('chat-embed');
  var history = load();
  var busy = false;
  var root, list, input, sendBtn, chips;

  // ------------------------------------------------------------------ dung giao dien
  function build() {
    root = el('section', 'vg-chat' + (embed ? ' vg-chat--embed' : ''));
    root.setAttribute('aria-label', 'Trợ lý VietGo');
    root.innerHTML =
      '<header class="vg-chat__head">' +
      '  <span class="vg-chat__avatar" aria-hidden="true"><i class="bi bi-robot"></i></span>' +
      '  <div class="vg-chat__title"><strong>Trợ lý VietGo</strong><small><span class="vg-dot"></span>Trả lời tự động 24/7</small></div>' +
      '  <button type="button" class="vg-chat__icon" data-act="reset" title="Bắt đầu cuộc trò chuyện mới" aria-label="Bắt đầu lại"><i class="bi bi-arrow-counterclockwise"></i></button>' +
      (embed ? '' : '  <button type="button" class="vg-chat__icon" data-act="close" title="Thu nhỏ" aria-label="Đóng khung chat"><i class="bi bi-x-lg"></i></button>') +
      '</header>' +
      '<div class="vg-chat__list" role="log" aria-live="polite"></div>' +
      '<div class="vg-chat__chips"></div>' +
      '<form class="vg-chat__form" autocomplete="off">' +
      '  <input type="text" maxlength="300" placeholder="Nhập câu hỏi, vd: xe Hà Nội đi Sa Pa tối nay" aria-label="Câu hỏi">' +
      '  <button type="submit" aria-label="Gửi"><i class="bi bi-send-fill"></i></button>' +
      '</form>' +
      '<div class="vg-chat__foot">Trợ lý tự động, thông tin tham khảo theo chính sách hiện hành · Hotline 1900 6868</div>';

    list = root.querySelector('.vg-chat__list');
    chips = root.querySelector('.vg-chat__chips');
    input = root.querySelector('input');
    sendBtn = root.querySelector('form button');

    root.querySelector('form').addEventListener('submit', function (e) {
      e.preventDefault();
      send(input.value);
    });
    root.querySelector('[data-act="reset"]').addEventListener('click', reset);
    var closeBtn = root.querySelector('[data-act="close"]');
    if (closeBtn) closeBtn.addEventListener('click', function () { toggle(false); });

    if (embed) {
      embed.appendChild(root);
    } else {
      var fab = el('button', 'vg-fab');
      fab.type = 'button';
      fab.setAttribute('aria-label', 'Mở trợ lý VietGo');
      fab.innerHTML = '<i class="bi bi-chat-dots-fill"></i><span>Hỏi trợ lý</span>';
      fab.addEventListener('click', function () { toggle(true); });
      document.body.appendChild(fab);
      document.body.appendChild(root);
      document.addEventListener('keydown', function (e) {
        if (e.key === 'Escape' && root.classList.contains('open')) toggle(false);
      });
      if (sessionStorage.getItem(STORE_KEY + '.open') === '1') toggle(true);
    }

    if (!history.length) history.push(WELCOME);
    history.forEach(function (m) { render(m, false); });
    showChips(last().suggestions || []);
    scrollEnd();

    // Cau hoi mau tren trang tro giup: <button data-ask="...">
    document.querySelectorAll('[data-ask]').forEach(function (b) {
      b.addEventListener('click', function () {
        if (!embed) toggle(true);
        send(b.getAttribute('data-ask'));
        if (embed) embed.scrollIntoView({ behavior: 'smooth', block: 'center' });
      });
    });
  }

  function toggle(open) {
    root.classList.toggle('open', open);
    document.body.classList.toggle('vg-chat-open', open);
    sessionStorage.setItem(STORE_KEY + '.open', open ? '1' : '0');
    if (open) setTimeout(function () { input.focus(); scrollEnd(); }, 50);
  }

  // ------------------------------------------------------------------ gui / nhan
  function send(text) {
    text = (text || '').trim();
    if (!text || busy) return;
    input.value = '';
    push({ from: 'me', text: text });
    showChips([]);
    busy = true;
    sendBtn.disabled = true;
    var typing = typingRow();
    var started = Date.now();

    var headers = { 'Content-Type': 'application/json', 'Accept': 'application/json' };
    var token = meta('_csrf'), header = meta('_csrf_header');
    if (token && header) headers[header] = token;

    fetch('/api/chatbot', { method: 'POST', headers: headers, credentials: 'same-origin', body: JSON.stringify({ message: text }) })
      .then(function (res) {
        if (res.status === 403) throw new Error('csrf');
        return res.json();
      })
      .then(function (data) {
        // giu hieu ung "dang go" toi thieu 400ms cho tu nhien
        var wait = Math.max(0, 400 - (Date.now() - started));
        setTimeout(function () {
          typing.remove();
          push({ from: 'bot', text: data.text, cards: data.cards, links: data.links, suggestions: data.suggestions });
          showChips(data.suggestions || []);
          done();
        }, wait);
      })
      .catch(function (err) {
        typing.remove();
        push({
          from: 'bot',
          text: err.message === 'csrf'
            ? 'Phiên làm việc đã hết hạn. Bạn **tải lại trang** rồi hỏi lại giúp mình nhé.'
            : 'Mất kết nối tới máy chủ, bạn thử lại sau giây lát nhé.'
        });
        done();
      });
  }

  function done() {
    busy = false;
    sendBtn.disabled = false;
    input.focus();
  }

  function reset() {
    history = [WELCOME];
    save();
    list.innerHTML = '';
    render(WELCOME, false);
    showChips(WELCOME.suggestions);
    var headers = { 'Content-Type': 'application/json' };
    var token = meta('_csrf'), header = meta('_csrf_header');
    if (token && header) headers[header] = token;
    fetch('/api/chatbot', { method: 'POST', headers: headers, credentials: 'same-origin', body: JSON.stringify({ message: 'bắt đầu lại' }) })
      .catch(function () { /* bo qua */ });
  }

  // ------------------------------------------------------------------ hien thi
  function push(m) {
    history.push(m);
    if (history.length > MAX_STORED) history = history.slice(history.length - MAX_STORED);
    save();
    render(m, true);
  }

  function render(m, animate) {
    var row = el('div', 'vg-msg vg-msg--' + m.from + (animate ? ' vg-in' : ''));
    var bubble = el('div', 'vg-bubble');
    bubble.innerHTML = format(m.text || '');
    row.appendChild(bubble);

    if (m.cards && m.cards.length) {
      var wrap = el('div', 'vg-cards');
      m.cards.forEach(function (c) {
        var a = el('a', 'vg-card');
        a.href = safeUrl(c.url);
        a.innerHTML =
          '<div class="vg-card__top"><strong>' + esc(c.title) + '</strong>' +
          (c.badge ? '<span class="vg-card__badge">' + esc(c.badge) + '</span>' : '') + '</div>' +
          (c.subtitle ? '<div class="vg-card__sub">' + esc(c.subtitle) + '</div>' : '') +
          (c.meta ? '<div class="vg-card__meta">' + esc(c.meta) + '</div>' : '');
        wrap.appendChild(a);
      });
      row.appendChild(wrap);
    }
    if (m.links && m.links.length) {
      var links = el('div', 'vg-links');
      m.links.forEach(function (l) {
        var a = el('a', 'vg-link');
        a.href = safeUrl(l.url);
        a.innerHTML = esc(l.label) + ' <i class="bi bi-arrow-right-short"></i>';
        links.appendChild(a);
      });
      row.appendChild(links);
    }
    list.appendChild(row);
    scrollEnd();
  }

  function typingRow() {
    var row = el('div', 'vg-msg vg-msg--bot vg-in');
    row.innerHTML = '<div class="vg-bubble vg-typing" aria-label="Trợ lý đang trả lời"><span></span><span></span><span></span></div>';
    list.appendChild(row);
    scrollEnd();
    return row;
  }

  function showChips(items) {
    chips.innerHTML = '';
    (items || []).slice(0, 5).forEach(function (s) {
      var b = el('button', 'vg-chip');
      b.type = 'button';
      b.textContent = s;
      b.addEventListener('click', function () { send(s); });
      chips.appendChild(b);
    });
    chips.style.display = items && items.length ? '' : 'none';
  }

  function scrollEnd() {
    if (list) list.scrollTop = list.scrollHeight;
  }

  // ------------------------------------------------------------------ tien ich
  function esc(s) {
    return String(s == null ? '' : s)
      .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;').replace(/'/g, '&#39;');
  }

  function format(s) {
    return esc(s)
      .replace(/\*\*(.+?)\*\*/g, '<strong>$1</strong>')
      .replace(/(^|[\s(])\*(?!\s)(.+?)\*(?=$|[\s.,!?:)])/g, '$1<em>$2</em>')
      .replace(/\n/g, '<br>');
  }

  /** Chi cho phep duong dan noi bo bat dau bang "/" (khong cho javascript:, http ngoai...). */
  function safeUrl(u) {
    return typeof u === 'string' && /^\/(?!\/)/.test(u) ? u : '#';
  }

  function meta(name) {
    var m = document.querySelector('meta[name="' + name + '"]');
    return m ? m.getAttribute('content') : null;
  }

  function el(tag, cls) {
    var e = document.createElement(tag);
    if (cls) e.className = cls;
    return e;
  }

  function last() {
    return history[history.length - 1] || {};
  }

  function load() {
    try {
      var v = JSON.parse(sessionStorage.getItem(STORE_KEY) || '[]');
      return Array.isArray(v) ? v : [];
    } catch (e) {
      return [];
    }
  }

  function save() {
    try {
      sessionStorage.setItem(STORE_KEY, JSON.stringify(history));
    } catch (e) { /* het bo nho: bo qua */ }
  }

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', build);
  else build();
})();
