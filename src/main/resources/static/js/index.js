/* Landing page: login + register. */
(function () {
  // already logged in -> straight to dashboard
  if (Api.user()) { window.location.replace('dashboard.html'); return; }

  const $ = (id) => document.getElementById(id);
  const loginForm = $('loginForm');
  const registerForm = $('registerForm');
  const errorBox = $('formError');

  function showError(msg) { errorBox.textContent = msg; errorBox.classList.remove('hidden'); }
  function clearError() { errorBox.classList.add('hidden'); }

  function showTab(which) {
    clearError();
    const login = which === 'login';
    loginForm.classList.toggle('hidden', !login);
    registerForm.classList.toggle('hidden', login);
    $('tabLogin').classList.toggle('active', login);
    $('tabRegister').classList.toggle('active', !login);
  }
  $('tabLogin').addEventListener('click', () => showTab('login'));
  $('tabRegister').addEventListener('click', () => showTab('register'));

  $('regRole').addEventListener('change', () => {
    const role = $('regRole').value;
    $('staffFields').classList.toggle('hidden', role === 'PATIENT');
    $('doctorFields').classList.toggle('hidden', role !== 'DOCTOR');
  });

  async function doLogin(email, password, button) {
    button.disabled = true;
    try {
      await Api.login(email, password);
      window.location.href = 'dashboard.html';
    } catch (e) {
      showError(e.status === 401 ? 'Wrong email or password.' : e.message);
      button.disabled = false;
    }
  }

  loginForm.addEventListener('submit', (e) => {
    e.preventDefault();
    clearError();
    doLogin($('loginEmail').value, $('loginPassword').value, $('loginBtn'));
  });

  registerForm.addEventListener('submit', async (e) => {
    e.preventDefault();
    clearError();
    const role = $('regRole').value;
    const body = {
      fullName: $('regName').value.trim(),
      email: $('regEmail').value.trim(),
      phone: $('regPhone').value.trim() || null,
      password: $('regPassword').value,
      role: role
    };
    if (role !== 'PATIENT') {
      body.staffCode = $('regStaffCode').value.trim();
    }
    if (role === 'DOCTOR') {
      body.specialization = $('regSpecialization').value.trim() || null;
      body.roomNumber = $('regRoom').value.trim() || null;
      body.qualification = $('regQualification').value.trim() || null;
    }

    const btn = $('registerBtn');
    btn.disabled = true;
    try {
      await Api.request('POST', '/api/auth/register', body);
      toast('Account created! Logging you in...', 'success');
      await doLogin(body.email, body.password, btn);
    } catch (err) {
      showError(err.message);
      btn.disabled = false;
    }
  });
})();
