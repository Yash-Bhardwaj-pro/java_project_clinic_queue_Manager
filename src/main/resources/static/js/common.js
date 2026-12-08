const Api = (() => {
  const AUTH_KEY = 'cq_auth';
  const USER_KEY = 'cq_user';
  const store = window.sessionStorage;

  function encode(email, password) {
    const bytes = new TextEncoder().encode(email + ':' + password);
    let bin = '';
    bytes.forEach(b => { bin += String.fromCharCode(b); });
    return btoa(bin);
  }

  async function request(method, url, body) {
    const headers = { 'Content-Type': 'application/json' };
    const auth = store.getItem(AUTH_KEY);
    if (auth) headers['Authorization'] = 'Basic ' + auth;

    let res;
    try {
      res = await fetch(url, { method, headers, body: body !== undefined ? JSON.stringify(body) : undefined });
    } catch (e) {
      throw new Error('Cannot reach the server. Is the application running?');
    }

    if (res.status === 204) return null;
    let data = null;
    try { data = await res.json(); } catch (e) { /* no body */ }

    if (!res.ok) {
      const err = new Error((data && (data.error || data.message)) || ('Request failed (' + res.status + ')'));
      err.status = res.status;
      throw err;
    }
    return data;
  }

  async function login(email, password) {
    store.setItem(AUTH_KEY, encode(email.trim().toLowerCase(), password));
    try {
      const me = await request('GET', '/api/auth/me');
      store.setItem(USER_KEY, JSON.stringify(me));
      return me;
    } catch (e) {
      store.removeItem(AUTH_KEY);
      throw e;
    }
  }

  function logout() { store.removeItem(AUTH_KEY); store.removeItem(USER_KEY); }

  function user() {
    try { return JSON.parse(store.getItem(USER_KEY)); } catch (e) { return null; }
  }

  return {
    request, login, logout, user,
    get: (url) => request('GET', url),
    post: (url, body) => request('POST', url, body === undefined ? {} : body)
  };
})();

/* ---------- UI helpers ---------- */

function esc(value) {
  return String(value === null || value === undefined ? '' : value)
    .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;').replace(/'/g, '&#39;');
}

function toast(message, type) {
  const root = document.getElementById('toasts');
  if (!root) return;
  const el = document.createElement('div');
  el.className = 'toast ' + (type || '');
  el.textContent = message;
  root.appendChild(el);
  setTimeout(() => el.remove(), 4500);
}

function todayISO() {
  const d = new Date();
  d.setMinutes(d.getMinutes() - d.getTimezoneOffset());
  return d.toISOString().slice(0, 10);
}

function fmtDate(iso) {
  if (!iso) return '-';
  const d = new Date(iso + 'T00:00:00');
  return d.toLocaleDateString(undefined, { weekday: 'short', day: 'numeric', month: 'short', year: 'numeric' });
}

function fmtTime(t) {            // "09:00:00" -> "09:00"
  return t ? String(t).slice(0, 5) : '-';
}

function fmtDateTime(iso) {      // "2026-12-03T10:30:00" -> "10:30 AM"
  if (!iso) return '-';
  const d = new Date(iso);
  return d.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
}

function statusLabel(s) {
  return String(s || '').replace(/_/g, ' ');
}

function badge(status) {
  return '<span class="badge ' + esc(status) + '">' + esc(statusLabel(status)) + '</span>';
}
