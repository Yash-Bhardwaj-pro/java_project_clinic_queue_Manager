(function () {
  const user = Api.user();
  if (!user) { window.location.replace('index.html'); return; }

  const isPatient = user.role === 'PATIENT';
  const isDoctor = user.role === 'DOCTOR';
  const isReceptionist = user.role === 'RECEPTIONIST';

  const view = document.getElementById('view');
  const modalRoot = document.getElementById('modalRoot');
  const state = { tab: null, sessionDate: todayISO(), queueSessionId: null, timer: null };

  document.getElementById('userName').textContent = user.fullName;
  document.getElementById('userRole').textContent = user.role;
  document.getElementById('logoutBtn').addEventListener('click', () => {
    Api.logout();
    window.location.href = 'index.html';
  });

  const TABS = isPatient
    ? [{ id: 'sessions', label: '🗓️ Book a token' }, { id: 'tokens', label: '🎫 My tokens' }, { id: 'medicines', label: '💊 My medicines' }]
    : [{ id: 'sessions', label: '🗓️ Sessions' }, { id: 'queue', label: '👥 Live queue' }];

  const tabsEl = document.getElementById('tabs');
  tabsEl.innerHTML = TABS.map(t => '<button type="button" data-tab="' + t.id + '">' + t.label + '</button>').join('');
  tabsEl.addEventListener('click', (e) => {
    const btn = e.target.closest('button[data-tab]');
    if (btn) showTab(btn.dataset.tab);
  });

  function stopTimer() {
    if (state.timer) { clearInterval(state.timer); state.timer = null; }
  }

  function emptyState(icon, title, text) {
    return '<div class="empty"><div class="big">' + icon + '</div><h3>' + esc(title) + '</h3><p>' + esc(text) + '</p></div>';
  }

  function handleError(err) {
    if (err && err.status === 401) {
      Api.logout();
      window.location.replace('index.html');
      return;
    }
    const msg = (err && err.message) || 'Something went wrong';
    toast(msg, 'error');
    if (view.querySelector('.spinner')) {
      view.innerHTML = emptyState('⚠️', 'Could not load this page', msg);
    }
  }

  function showTab(id) {
    stopTimer();
    state.tab = id;
    tabsEl.querySelectorAll('button').forEach(b => b.classList.toggle('active', b.dataset.tab === id));
    view.innerHTML = '<div class="spinner"></div>';
    const renderers = { sessions: renderSessions, tokens: renderTokens, medicines: renderMedicines, queue: renderQueue };
    renderers[id]().catch(handleError);
  }

  function refreshCurrent() {
    if (state.tab === 'tokens') return refreshTokens();
    if (state.tab === 'queue') return loadQueue();
    return renderSessions();
  }

  // ------------------------------------------------------------------ modal

  function openModal(title, bodyHtml) {
    modalRoot.innerHTML =
      '<div class="modal-backdrop" data-action="backdrop"><div class="modal">' +
      '<div class="modal-head"><h3>' + esc(title) + '</h3>' +
      '<button type="button" data-action="closeModal" aria-label="Close">&times;</button></div>' +
      bodyHtml + '</div></div>';
  }
  function closeModal() { modalRoot.innerHTML = ''; }
  document.addEventListener('keydown', (e) => { if (e.key === 'Escape') closeModal(); });

  // ------------------------------------------------------------------ sessions tab

  function sessionCard(s) {
    const pct = s.maxTokens > 0 ? Math.min(100, Math.round(s.tokensIssued * 100 / s.maxTokens)) : 0;
    const full = s.tokensAvailable <= 0;
    const barClass = full ? 'full' : (pct >= 70 ? 'warn' : '');
    const canBook = s.status === 'OPEN' && !full;

    let actions = '';
    if (isPatient) {
      const label = s.status === 'CLOSED' ? 'Booking closed' : (full ? 'Session full' : 'Book token');
      actions = '<button class="btn sm" data-action="book" data-id="' + s.id + '"' + (canBook ? '' : ' disabled') + '>' + label + '</button>';
    } else {
      actions = '<button class="btn sm" data-action="openQueue" data-id="' + s.id + '">Open queue</button>';
      if (isReceptionist) {
        actions += '<button class="btn sm ghost" data-action="book" data-id="' + s.id + '"' + (canBook ? '' : ' disabled') + '>Book walk-in</button>';
      }
      if (s.status === 'OPEN') {
        actions += '<button class="btn sm secondary" data-action="closeSession" data-id="' + s.id + '">Close booking</button>';
      }
    }

    return '<div class="card">' +
      '<div style="display:flex;justify-content:space-between;align-items:start;gap:.5rem"><h3>' + esc(s.doctorName) + '</h3>' + badge(s.status) + '</div>' +
      '<div class="meta">' + esc(s.specialization) + (s.roomNumber ? ' &bull; Room ' + esc(s.roomNumber) : '') + '</div>' +
      '<div>📅 ' + fmtDate(s.sessionDate) + '</div>' +
      '<div>🕘 ' + fmtTime(s.startTime) + ' - ' + fmtTime(s.endTime) + ' &bull; ~' + s.avgMinutesPerPatient + ' min/patient</div>' +
      '<div class="progress ' + barClass + '"><div style="width:' + pct + '%"></div></div>' +
      '<div class="small muted">' + s.tokensIssued + ' of ' + s.maxTokens + ' tokens issued &bull; ' + s.tokensAvailable + ' left</div>' +
      '<div class="actions">' + actions + '</div></div>';
  }

  function createSessionForm(doctors) {
    const doctorSelect = isReceptionist
      ? '<div class="field"><label>Doctor</label><select name="doctorId" required>' +
        (doctors.length
          ? doctors.map(d => '<option value="' + d.id + '">' + esc(d.name) + ' - ' + esc(d.specialization) + '</option>').join('')
          : '<option value="">No doctors registered yet</option>') +
        '</select></div>'
      : '';
    return '<details class="inline-form"><summary>➕ Create a new session</summary>' +
      '<form id="sessionForm">' + doctorSelect +
      '<div class="row">' +
      '<div class="field"><label>Date</label><input type="date" name="sessionDate" value="' + todayISO() + '" min="' + todayISO() + '" required></div>' +
      '<div class="field"><label>Start</label><input type="time" name="startTime" value="09:00" required></div>' +
      '<div class="field"><label>End</label><input type="time" name="endTime" value="13:00" required></div>' +
      '<div class="field"><label>Avg min / patient</label><input type="number" name="avgMinutesPerPatient" value="10" min="1" max="120" required></div>' +
      '<div class="field"><label>Max tokens</label><input type="number" name="maxTokens" value="20" min="1" max="500" required></div>' +
      '</div><button class="btn" type="submit">Create session</button></form></details>';
  }

  async function renderSessions() {
    const url = '/api/sessions' + (state.sessionDate ? '?date=' + state.sessionDate : '');
    const [sessions, doctors] = await Promise.all([
      Api.get(url),
      isReceptionist ? Api.get('/api/doctors') : Promise.resolve([])
    ]);

    let html =
      '<div class="panel-head"><div><h2>' + (isPatient ? 'Book a token' : 'Clinic sessions') + '</h2>' +
      '<p class="muted small" style="margin:0">' + (state.sessionDate ? 'Showing ' + fmtDate(state.sessionDate) : 'Showing all upcoming sessions') + '</p></div>' +
      '<div class="controls"><input type="date" id="filterDate" value="' + (state.sessionDate || '') + '">' +
      '<button class="btn sm" data-action="filterDate">Show</button>' +
      '<button class="btn sm ghost" data-action="showUpcoming">All upcoming</button></div></div>';

    if (!isPatient) html += createSessionForm(doctors);

    html += sessions.length
      ? '<div class="grid">' + sessions.map(sessionCard).join('') + '</div>'
      : emptyState('🗓️', 'No sessions found', isPatient ? 'Try another date or check back later.' : 'Create a session above to start taking bookings.');

    if (!isPatient) {
      html += '<p style="margin-top:1.5rem"><button class="btn sm secondary" data-action="runReminders">💊 Run medicine reminders now</button></p>';
    }
    view.innerHTML = html;
  }

  // ------------------------------------------------------------------ patient: my tokens

  function tokenCard(t) {
    let body = '';
    if (t.status === 'WAITING') {
      body = '<div class="stat-line">' +
        '<div><span>People ahead</span><strong>' + t.tokensAhead + '</strong></div>' +
        '<div><span>Est. wait</span><strong>' + t.estimatedWaitMinutes + ' min</strong></div>' +
        '<div><span>Expected around</span><strong>' + fmtDateTime(t.estimatedTime) + '</strong></div></div>' +
        '<div class="actions"><button class="btn sm danger" data-action="cancelToken" data-id="' + t.tokenId + '">Cancel token</button></div>';
    } else if (t.status === 'IN_CONSULTATION') {
      body = '<div class="your-turn">🔔 It\'s your turn - please go in to the doctor!</div>';
    } else if (t.status === 'NO_SHOW') {
      body = '<p class="muted small" style="margin-top:.5rem">You were marked as a no-show. Please book a new token.</p>';
    } else if (t.status === 'COMPLETED') {
      body = '<p class="muted small" style="margin-top:.5rem">Consultation finished. Check "My medicines" for your prescription.</p>';
    }
    return '<div class="card"><div class="token-card">' +
      '<div class="token-no"><small>TOKEN</small><strong>' + t.tokenNumber + '</strong></div>' +
      '<div class="token-body"><h3>' + esc(t.doctorName) + '</h3>' +
      '<div class="meta">' + fmtDate(t.sessionDate) + '</div>' + badge(t.status) + body + '</div></div></div>';
  }

  function tokensHtml(tokens) {
    return tokens.length
      ? '<div class="grid">' + tokens.map(tokenCard).join('') + '</div>'
      : emptyState('🎫', 'No tokens yet', 'Go to "Book a token" to get in the queue.');
  }

  async function renderTokens() {
    const tokens = await Api.get('/api/queue/my-tokens');
    view.innerHTML =
      '<div class="panel-head"><div><h2>My tokens</h2><p class="muted small" style="margin:0">Updates automatically every 10 seconds</p></div>' +
      '<button class="btn sm secondary" data-action="refresh">↻ Refresh</button></div>' +
      '<div id="tokenArea">' + tokensHtml(tokens) + '</div>';
    state.timer = setInterval(() => { refreshTokens().catch(() => {}); }, 10000);
  }

  async function refreshTokens() {
    const area = document.getElementById('tokenArea');
    if (!area) return;
    area.innerHTML = tokensHtml(await Api.get('/api/queue/my-tokens'));
  }

  // ------------------------------------------------------------------ patient: my medicines

  function medicineCard(m) {
    const pct = m.status === 'NOT_STARTED' || m.durationDays === 0
      ? 0
      : Math.min(100, Math.round((m.durationDays - m.daysLeft) * 100 / m.durationDays));
    const barClass = m.status === 'REFILL_DUE' ? 'full' : (m.status === 'COURSE_ENDING' ? 'warn' : '');
    return '<div class="card">' +
      '<div style="display:flex;justify-content:space-between;align-items:start;gap:.5rem"><h3>💊 ' + esc(m.medicineName) + '</h3>' + badge(m.status) + '</div>' +
      '<div class="meta">' + esc(m.dosageInstructions || '') + (m.doctorName ? ' &bull; ' + esc(m.doctorName) : '') + '</div>' +
      '<div class="progress ' + barClass + '"><div style="width:' + pct + '%"></div></div>' +
      '<div class="small muted">' + m.daysLeft + ' of ' + m.durationDays + ' days left</div>' +
      '<div class="stat-line">' +
      '<div><span>Tablets left</span><strong>' + m.tabletsRemaining + '</strong></div>' +
      '<div><span>Doses / day</span><strong>' + m.dailyDoses + '</strong></div>' +
      '<div><span>Course ends</span><strong>' + fmtDate(m.courseEndDate) + '</strong></div>' +
      (m.needsRefill ? '<div><span>Refill needed on</span><strong>' + fmtDate(m.runOutDate) + '</strong></div>' : '') +
      '</div><p style="margin:.7rem 0 0" class="small">' + esc(m.message) + '</p></div>';
  }

  async function renderMedicines() {
    const meds = await Api.get('/api/prescriptions/my-medicines');
    view.innerHTML =
      '<div class="panel-head"><div><h2>My medicines</h2><p class="muted small" style="margin:0">Course progress and refill alerts</p></div></div>' +
      (meds.length
        ? '<div class="grid">' + meds.map(medicineCard).join('') + '</div>'
        : emptyState('💊', 'No medicines yet', 'Medicines prescribed by your doctor will appear here.'));
  }

  // ------------------------------------------------------------------ staff: live queue

  async function renderQueue() {
    let sessions = await Api.get('/api/sessions');
    if (isDoctor) sessions = sessions.filter(s => s.doctorId === user.doctorId);

    if (!sessions.length) {
      view.innerHTML = emptyState('👥', 'No sessions to manage', 'Create a session in the Sessions tab first.');
      return;
    }
    if (!sessions.some(s => s.id === state.queueSessionId)) {
      const today = todayISO();
      const pick = sessions.find(s => s.sessionDate === today) || sessions[0];
      state.queueSessionId = pick.id;
    }

    const options = sessions.map(s =>
      '<option value="' + s.id + '"' + (s.id === state.queueSessionId ? ' selected' : '') + '>' +
      esc(s.doctorName) + ' - ' + esc(s.sessionDate) + ' ' + fmtTime(s.startTime) + '-' + fmtTime(s.endTime) + '</option>').join('');

    view.innerHTML =
      '<div class="panel-head"><div><h2>Live queue</h2><p class="muted small" style="margin:0">Refreshes every 8 seconds</p></div>' +
      '<div class="controls"><select id="queueSelect">' + options + '</select>' +
      '<button class="btn sm secondary" data-action="refresh">↻ Refresh</button></div></div>' +
      '<div id="queuePanel"><div class="spinner"></div></div>';

    await loadQueue();
    state.timer = setInterval(() => { loadQueue().catch(() => {}); }, 8000);
  }

  function queueRow(e) {
    let actions = '';
    if (e.status === 'WAITING') {
      actions = '<button class="btn sm warn" data-action="noShow" data-id="' + e.tokenId + '">No-show</button>' +
                '<button class="btn sm secondary" data-action="cancelToken" data-id="' + e.tokenId + '">Cancel</button>';
    } else if (e.status === 'IN_CONSULTATION') {
      actions = '<button class="btn sm" data-action="complete" data-id="' + e.tokenId + '">Complete</button>' +
                '<button class="btn sm warn" data-action="noShow" data-id="' + e.tokenId + '">No-show</button>';
    }
    if (isDoctor && (e.status === 'IN_CONSULTATION' || e.status === 'COMPLETED')) {
      actions += '<button class="btn sm ghost" data-action="prescribe" data-id="' + e.tokenId + '" data-name="' + esc(e.patientName) + '">Prescribe</button>';
    }
    const wait = e.status === 'WAITING'
      ? e.estimatedWaitMinutes + ' min (' + fmtDateTime(e.estimatedTime) + ')'
      : '-';
    return '<tr>' +
      '<td><strong>#' + e.tokenNumber + '</strong></td>' +
      '<td>' + esc(e.patientName) + (e.symptoms ? '<div class="small muted">' + esc(e.symptoms) + '</div>' : '') + '</td>' +
      '<td>' + badge(e.status) + '</td>' +
      '<td>' + wait + '</td>' +
      '<td><div class="row-actions">' + actions + '</div></td></tr>';
  }

  function queueHtml(q) {
    return '<div class="stats">' +
      '<div class="stat serving"><span>Now serving</span><strong>' + (q.currentlyServing === null ? '-' : '#' + q.currentlyServing) + '</strong></div>' +
      '<div class="stat"><span>Waiting</span><strong>' + q.waitingCount + '</strong></div>' +
      '<div class="stat"><span>Completed</span><strong>' + q.completedCount + '</strong></div>' +
      '<div class="stat"><span>No-show</span><strong>' + q.noShowCount + '</strong></div>' +
      '<div class="stat"><span>Avg min / patient</span><strong>' + q.averageMinutesPerPatient + '</strong></div>' +
      '<div class="stat"><span>Tokens issued</span><strong>' + q.tokensIssued + '/' + q.maxTokens + '</strong></div></div>' +
      '<p><button class="btn" data-action="callNext" data-id="' + q.sessionId + '">📣 Call next patient</button> ' +
      '<span class="small muted">' + esc(q.doctorName) + ' &bull; ' + fmtDate(q.sessionDate) + ' &bull; ' + fmtTime(q.startTime) + '-' + fmtTime(q.endTime) + '</span></p>' +
      (q.entries.length
        ? '<div class="table-wrap"><table><thead><tr><th>Token</th><th>Patient</th><th>Status</th><th>Est. wait</th><th>Actions</th></tr></thead><tbody>' +
          q.entries.map(queueRow).join('') + '</tbody></table></div>'
        : emptyState('🪑', 'Nobody has booked yet', 'Tokens will appear here as patients book.'));
  }

  async function loadQueue() {
    const panel = document.getElementById('queuePanel');
    if (!panel || !state.queueSessionId) return;
    const q = await Api.get('/api/queue/sessions/' + state.queueSessionId);
    panel.innerHTML = queueHtml(q);
  }

  // ------------------------------------------------------------------ modals: book + prescribe

  function openBookModal(sessionId) {
    const emailField = isReceptionist
      ? '<div class="field"><label>Patient email (must have a patient account)</label><input type="email" name="patientEmail" required></div>'
      : '';
    openModal(isReceptionist ? 'Book token for a patient' : 'Book a token',
      '<form id="bookForm" data-session="' + esc(sessionId) + '">' + emailField +
      '<div class="field"><label>Symptoms / reason for visit (optional)</label><textarea name="symptoms" maxlength="255" placeholder="e.g. fever and cough since 2 days"></textarea></div>' +
      '<button class="btn block" type="submit">Confirm booking</button></form>');
  }

  function medRowHtml() {
    return '<div class="med-row"><button type="button" class="remove" data-action="removeMed" title="Remove">&times;</button>' +
      '<div class="row">' +
      '<div class="field"><label>Medicine</label><input name="medicineName" placeholder="Amoxicillin 500mg" required></div>' +
      '<div class="field"><label>Instructions</label><input name="dosageInstructions" placeholder="After food"></div></div>' +
      '<div class="row">' +
      '<div class="field"><label>Doses / day</label><input type="number" name="dailyDoses" min="1" max="12" value="2" required></div>' +
      '<div class="field"><label>Tablets given</label><input type="number" name="totalTabletsGiven" min="1" value="10" required></div>' +
      '<div class="field"><label>Course (days)</label><input type="number" name="durationDays" min="1" max="365" value="5" required></div>' +
      '<div class="field"><label>Start date</label><input type="date" name="startDate" value="' + todayISO() + '"></div></div></div>';
  }

  function openPrescribeModal(tokenId, patientName) {
    openModal('Prescription - ' + (patientName || 'patient'),
      '<form id="prescribeForm" data-token="' + esc(tokenId) + '">' +
      '<div class="field"><label>Notes / diagnosis</label><textarea name="notes" maxlength="1000"></textarea></div>' +
      '<div id="medList">' + medRowHtml() + '</div>' +
      '<p><button type="button" class="btn sm ghost" data-action="addMed">+ Add another medicine</button></p>' +
      '<p class="small muted">If tablets given are fewer than doses/day &times; days, the patient gets a refill reminder before they run out.</p>' +
      '<button class="btn block" type="submit">Save prescription</button></form>');
  }

  // ------------------------------------------------------------------ click actions

  async function doAction(action, el) {
    const id = el.dataset.id;
    switch (action) {
      case 'backdrop': return;
      case 'closeModal': closeModal(); return;
      case 'refresh': await refreshCurrent(); return;

      case 'filterDate': {
        const input = document.getElementById('filterDate');
        state.sessionDate = input && input.value ? input.value : null;
        showTab('sessions');
        return;
      }
      case 'showUpcoming': state.sessionDate = null; showTab('sessions'); return;

      case 'book': openBookModal(id); return;
      case 'openQueue': state.queueSessionId = Number(id); showTab('queue'); return;

      case 'closeSession':
        if (!confirm('Close booking for this session? Patients will no longer be able to book.')) return;
        await Api.post('/api/sessions/' + id + '/close');
        toast('Booking closed', 'success');
        await renderSessions();
        return;

      case 'cancelToken':
        if (!confirm('Cancel this token?')) return;
        await Api.post('/api/queue/tokens/' + id + '/cancel');
        toast('Token cancelled', 'success');
        await refreshCurrent();
        return;

      case 'callNext': {
        const e = await Api.post('/api/queue/sessions/' + id + '/call-next');
        toast('Now serving token #' + e.tokenNumber + (e.patientName ? ' - ' + e.patientName : ''), 'success');
        await loadQueue();
        return;
      }
      case 'complete':
        await Api.post('/api/queue/tokens/' + id + '/complete');
        toast('Consultation completed', 'success');
        await loadQueue();
        return;
      case 'noShow':
        if (!confirm('Mark this patient as a no-show? Everyone behind moves up.')) return;
        await Api.post('/api/queue/tokens/' + id + '/no-show');
        toast('Marked as no-show - queue updated', 'success');
        await loadQueue();
        return;

      case 'prescribe': openPrescribeModal(id, el.dataset.name); return;
      case 'addMed': document.getElementById('medList').insertAdjacentHTML('beforeend', medRowHtml()); return;
      case 'removeMed': {
        const rows = document.querySelectorAll('#medList .med-row');
        if (rows.length > 1) el.closest('.med-row').remove();
        else toast('A prescription needs at least one medicine', 'error');
        return;
      }

      case 'runReminders': {
        const r = await Api.post('/api/prescriptions/reminders/run');
        toast(r.remindersSent + ' reminder(s) sent (see the server console)', 'success');
        return;
      }
      default: return;
    }
  }

  document.addEventListener('click', async (e) => {
    const el = e.target.closest('[data-action]');
    if (!el) return;
    if (el.dataset.action === 'backdrop' && e.target !== el) return;   // click inside the modal, not on the dark backdrop
    const wasDisabled = el.disabled;
    el.disabled = true;
    try {
      await doAction(el.dataset.action, el);
    } catch (err) {
      handleError(err);
    } finally {
      if (document.body.contains(el)) el.disabled = wasDisabled;
    }
  });

  // ------------------------------------------------------------------ form submits

  document.addEventListener('change', (e) => {
    if (e.target.id === 'queueSelect') {
      state.queueSessionId = Number(e.target.value);
      const panel = document.getElementById('queuePanel');
      if (panel) panel.innerHTML = '<div class="spinner"></div>';
      loadQueue().catch(handleError);
    }
  });

  document.addEventListener('submit', async (e) => {
    const form = e.target;
    if (!form.id) return;
    e.preventDefault();
    const submitBtn = form.querySelector('button[type=submit]');
    if (submitBtn) submitBtn.disabled = true;
    try {
      if (form.id === 'sessionForm') await submitSession(form);
      else if (form.id === 'bookForm') await submitBooking(form);
      else if (form.id === 'prescribeForm') await submitPrescription(form);
    } catch (err) {
      handleError(err);
    } finally {
      if (submitBtn && document.body.contains(submitBtn)) submitBtn.disabled = false;
    }
  });

  async function submitSession(form) {
    const f = form.elements;
    const body = {
      sessionDate: f.sessionDate.value,
      startTime: f.startTime.value,
      endTime: f.endTime.value,
      avgMinutesPerPatient: Number(f.avgMinutesPerPatient.value),
      maxTokens: Number(f.maxTokens.value)
    };
    if (isReceptionist) body.doctorId = Number(f.doctorId.value);
    await Api.post('/api/sessions', body);
    toast('Session created', 'success');
    state.sessionDate = body.sessionDate;
    await renderSessions();
  }

  async function submitBooking(form) {
    const f = form.elements;
    const body = { sessionId: Number(form.dataset.session), symptoms: f.symptoms.value.trim() || null };
    if (isReceptionist) body.patientEmail = f.patientEmail.value.trim();
    const entry = await Api.post('/api/queue/book', body);
    closeModal();
    toast('Token #' + entry.tokenNumber + ' booked' + (entry.patientName ? ' for ' + entry.patientName : '') +
      '. Expected around ' + fmtDateTime(entry.estimatedTime), 'success');
    if (isPatient) showTab('tokens');
    else await refreshCurrent();
  }

  async function submitPrescription(form) {
    const rows = form.querySelectorAll('.med-row');
    const medicines = Array.from(rows).map(row => {
      const g = (name) => row.querySelector('[name=' + name + ']').value;
      return {
        medicineName: g('medicineName').trim(),
        dosageInstructions: g('dosageInstructions').trim() || null,
        dailyDoses: Number(g('dailyDoses')),
        totalTabletsGiven: Number(g('totalTabletsGiven')),
        durationDays: Number(g('durationDays')),
        startDate: g('startDate') || null
      };
    });
    await Api.post('/api/prescriptions', {
      tokenId: Number(form.dataset.token),
      notes: form.elements.notes.value.trim() || null,
      medicines: medicines
    });
    closeModal();
    toast('Prescription saved. The patient can now track the course.', 'success');
    await loadQueue();
  }

  // ------------------------------------------------------------------ go
  showTab(TABS[0].id);
})();
