const root = document.querySelector('#app');
const announcements = document.querySelector('#announcement');
const loansPath = '/api/v1/loans';
const staffPath = '/api/v1/admin';
const sessionKey = 'yelobank.session';
const uuidPattern = /^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i;
const staffRoles = ['LOAN_OFFICER', 'ADMIN'];
const pending = ['PENDING', 'SCORED', 'KYC_PENDING', 'KYC_FAILED', 'DOCUMENTS_SIGNED', 'APPROVED', 'DISBURSED', 'PENDING_MANUAL_REVIEW'];
const statusLabels = {
  PENDING: 'Scoring in progress', SCORED: 'Preparing offer', SCORING_FAILED: 'Scoring needs attention',
  OFFER_GENERATED: 'Offer ready', OFFER_ACCEPTED: 'Identity check required', KYC_PENDING: 'Checking identity',
  KYC_PASSED: 'Ready to sign', KYC_FAILED: 'Identity check flagged', PENDING_MANUAL_REVIEW: 'In manual review',
  DOCUMENTS_SIGNED: 'Signed', APPROVED: 'Approved', DISBURSED: 'Disbursed',
  DISBURSED_FAILED: 'Disbursement needs attention', ACTIVE: 'Active', REJECTED: 'Rejected'
};
const currency = new Intl.NumberFormat('en-AZ', { style: 'currency', currency: 'AZN', currencyDisplay: 'code' });
const shortDate = new Intl.DateTimeFormat('en-GB', { dateStyle: 'medium' });
let session = readSession();
let refreshing;
let view = 0;
let pollTimer;
let detailPages = new Map();
let actionPending = false;
let flash = '';
let submittedLoan;

function readSession() {
  try {
    const saved = JSON.parse(sessionStorage.getItem(sessionKey));
    return saved?.accessToken && saved?.refreshToken ? saved : null;
  } catch {
    return null;
  }
}

function saveSession(value) {
  session = value;
  if (value) sessionStorage.setItem(sessionKey, JSON.stringify(value));
  else sessionStorage.removeItem(sessionKey);
}

function claims() {
  try {
    const segment = session.accessToken.split('.')[1].replace(/-/g, '+').replace(/_/g, '/');
    return JSON.parse(new TextDecoder().decode(Uint8Array.from(atob(segment), c => c.charCodeAt(0))));
  } catch {
    return {};
  }
}

class ApiError extends Error {
  constructor(status, body) {
    super(status === 429 ? 'Too many requests. Wait a moment and try again.' : status === 403 ?
      'Your account does not have access to this action.' : body?.message || `Request failed (HTTP ${status}).`);
    this.status = status;
    this.fields = body?.fieldErrors || {};
  }
}

/** @param {string} path
 * @param {{method?: string, body?: FormData | Record<string, unknown>, key?: string, token?: string}} [options]
 */
async function request(path, { method = 'GET', body, key, token } = {}) {
  const headers = { Accept: 'application/json' };
  if (token) headers.Authorization = `Bearer ${token}`;
  if (key) headers['Idempotency-Key'] = key;
  let payload;
  if (body && !(body instanceof FormData)) {
    headers['Content-Type'] = 'application/json';
    payload = JSON.stringify(body);
  } else {
    payload = body instanceof FormData ? body : undefined;
  }
  const send = () => fetch(path, { method, headers, body: payload, signal: AbortSignal.timeout(25000) });
  let response = await send();
  if (method === 'GET' && response.status === 429) {
    await response.body?.cancel();
    await new Promise(resolve => setTimeout(resolve, 1100));
    response = await send();
  }
  const result = await response.json().catch(() => null);
  if (!response.ok) throw new ApiError(response.status, result);
  return result;
}

function rotate() {
  if (refreshing) return refreshing;
  const previous = session;
  if (!previous) return Promise.reject(new ApiError(401, null));
  refreshing = request('/auth/refresh', { method: 'POST', body: { refreshToken: previous.refreshToken } })
    .then(next => {
      if (session !== previous) throw new ApiError(401, null);
      saveSession(next);
    })
    .catch(error => {
      if (error.status === 401 && session === previous) {
        signOut('Your session expired. Sign in to continue.');
      }
      throw error;
    })
    .finally(() => { refreshing = null; });
  return refreshing;
}

async function api(path, options) {
  const token = session?.accessToken;
  try {
    return await request(path, { ...options, token });
  } catch (error) {
    if (error.status !== 401 || !session) throw error;
    if (session.accessToken === token) await rotate();
    if (!session) throw error;
    const refreshed = session;
    try {
      return await request(path, { ...options, token: refreshed.accessToken });
    } catch (retryError) {
      if (retryError.status === 401 && session === refreshed) signOut('Your session expired. Sign in to continue.');
      throw retryError;
    }
  }
}

function safe(value) {
  return String(value ?? '').replace(/[&<>"']/g, char => (
    { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[char]
  ));
}

function date(value) {
  if (!value) return '—';
  const parsed = new Date(value.length === 10 ? `${value}T12:00:00` : value);
  return Number.isNaN(parsed.getTime()) ? '—' : shortDate.format(parsed);
}

function money(value) {
  return value == null ? '—' : currency.format(value);
}

function status(value) {
  const tone = ['ACTIVE', 'KYC_PASSED', 'OFFER_GENERATED', 'PAID'].includes(value) ? 'good' :
    ['REJECTED', 'DISBURSED_FAILED', 'SCORING_FAILED'].includes(value) ? 'bad' :
      pending.includes(value) ? 'warn' : '';
  return `<span class="tag ${tone}">${safe(statusLabels[value] || value?.replaceAll('_', ' ') || 'Unknown')}</span>`;
}

function notify(text) {
  announcements.textContent = text;
}

function go(route) {
  if (location.hash === `#${route}`) void render();
  else location.hash = route;
}

function signOut(message = '') {
  view++;
  clearTimeout(pollTimer);
  saveSession(null);
  detailPages = new Map();
  submittedLoan = null;
  flash = message;
  go('/login');
}

const brand = `<a class="brand" href="#/" aria-label="YeloBank home"><span class="brand-mark" aria-hidden="true">Y</span> YeloBank</a>`;

function authentication(register) {
  const message = flash;
  flash = '';
  root.innerHTML = `<main class="auth-layout">
    <section class="auth-side">
      <header>${brand}</header>
      <div class="auth-form">
        <nav class="auth-switch" aria-label="Account access">
          <a href="#/login" ${register ? '' : 'aria-current="page"'}>Sign in</a>
          <a href="#/register" ${register ? 'aria-current="page"' : ''}>Create account</a>
        </nav>
        <h1>${register ? 'Create account' : 'Welcome back.'}</h1>
        <p class="muted">${register ? 'Use synthetic details for this local demo.' : 'Sign in to your loan workspace.'}</p>
        <div class="notice" role="status">${safe(message)}</div>
        <form data-form="${register ? 'register' : 'login'}">
          ${register ? `<label>Full name<input name="fullName" autocomplete="name" maxlength="255" required></label>
            <div class="input-grid">
              <label>FIN code<input name="finCode" pattern="[A-Za-z0-9]{1,32}" maxlength="32" required></label>
              <label>Phone<input name="phone" type="tel" autocomplete="tel" pattern="\\+[1-9][0-9]{7,14}" placeholder="+994501234567" required></label>
            </div>` : ''}
          <label>Email address<input name="email" type="email" autocomplete="email" maxlength="255" required></label>
          <label>Password<input name="password" type="password" autocomplete="${register ? 'new-password' : 'current-password'}" ${register ? 'minlength="8" aria-describedby="password-hint"' : 'maxlength="128"'} required>
          ${register ? '<small id="password-hint">At least 8 characters and at most 72 UTF-8 bytes.</small>' : ''}</label>
          <p class="notice error" role="alert" data-error></p>
          <button class="btn" type="submit">${register ? 'Create account' : 'Sign in'} <span aria-hidden="true">↗</span></button>
        </form>
      </div>
      <footer class="muted">Local portfolio simulation</footer>
    </section>
    <aside class="auth-art" aria-label="About this workspace">
      <div class="art-grid" aria-hidden="true"></div>
      <div class="art-caption"><h2>Your loan, in view.</h2><p>Apply for a simulated loan, track its status, and view your repayment schedule.</p></div>
      <div class="art-card" aria-hidden="true"><span>YELOBANK</span><strong>Loan workspace</strong><span>AZN</span></div>
      <div class="art-footer">Customer and loan officer access</div>
    </aside>
  </main>`;
}

function shell(content, officer, loading = false) {
  root.innerHTML = `<header class="topbar">${brand}<nav aria-label="Workspace">
    <a href="#/">${officer ? 'Review queue' : 'My loans'}</a>
    <button class="btn outline" type="button" data-action="logout">Sign out</button>
    </nav></header><main class="container"><p class="notice" role="status">${loading ? '' : safe(flash)}</p>${content}</main>`;
  if (!loading) flash = '';
}

function pagination(data, base) {
  const current = data.page || 0;
  const next = (current + 1) * data.size < data.totalElements;
  if (!next && !current) return '';
  const sep = base.includes('?') ? '&' : '?';
  return `<nav class="pagination" aria-label="Pagination">
    ${current ? `<a class="btn outline" href="#${safe(base)}${sep}page=${current - 1}">Previous</a>` : ''}
    <span>Page ${current + 1}</span>
    ${next ? `<a class="btn outline" href="#${safe(base)}${sep}page=${current + 1}">Next</a>` : ''}
  </nav>`;
}

function overview(data, officer) {
  const rows = data.items.map(loan => `<tr>
    <td><a href="#/loan/${safe(loan.id)}">${safe(loan.purpose)}</a></td><td>${money(loan.amount)}</td>
    <td>${safe(loan.termMonths)} months</td><td>${status(loan.status)}</td><td>${date(loan.createdAt)}</td>
  </tr>`).join('');
  shell(`<section class="hero"><div>
    <p class="eyebrow">${officer ? 'Officer workspace' : 'Customer workspace'}</p>
    <h1>${officer ? 'Review queue.' : 'My loans.'}</h1>
    <p>${officer ? 'Review applications flagged for a manual decision.' : 'Track applications, offers, and repayments.'}</p>
  </div>${officer ? '' : '<a class="btn light" href="#/apply">New application <span aria-hidden="true">↗</span></a>'}</section>
  <section class="panel">
    <div class="section-head"><h2>${officer ? 'Pending review' : 'Applications'}</h2><span class="muted">${safe(data.totalElements)} total</span></div>
    ${rows ? `<div class="table-scroll"><table><thead><tr><th>Purpose</th><th>Amount</th><th>Term</th><th>Status</th><th>Applied</th></tr></thead><tbody>${rows}</tbody></table></div>` :
    `<p class="muted">${officer ? 'The queue is clear.' : 'You have no applications yet.'}</p>`}
    ${pagination(data, '/')}
  </section>
  ${officer ? `<section class="panel form-panel"><div class="section-head"><h2>Find a loan</h2></div>
    <form class="form-stack" data-form="lookup"><label>Loan ID<input name="id" placeholder="Loan UUID" required></label>
    <p class="notice error" data-error role="alert"></p><button class="btn outline">Open loan</button></form></section>` : ''}`, officer);
}

function applyPage() {
  shell(`<div class="page-title"><a href="#/">← My loans</a><h1>New application</h1></div>
    <section class="panel form-panel"><form class="form-stack" data-form="apply">
      <div class="input-grid"><label>Amount (AZN)<input type="number" name="amount" min="1" max="100000" step=".01" required></label>
      <label>Term (months)<input type="number" name="termMonths" min="1" max="120" step="1" required></label></div>
      <label>Purpose<input name="purpose" maxlength="255" required></label>
      <p class="notice error" data-error role="alert"></p><button class="btn">Submit application</button>
    </form></section>`, false);
}

function facts(entries) {
  return `<dl class="facts">${entries.map(([key, value]) => `<div><dt>${safe(key)}</dt><dd>${safe(value)}</dd></div>`).join('')}</dl>`;
}

function actionButton(action, text, tone = '') {
  return `<button class="btn ${tone}" type="button" data-action="${action}">${text}</button>`;
}

function offerPanel(offer, loan) {
  if (!offer) return '';
  const expired = offer.expiresAt && Date.parse(offer.expiresAt) <= Date.now();
  return `<section class="panel"><h2>Loan offer</h2>
    ${facts([['Amount', money(offer.offeredAmount)], ['Rate', `${offer.interestRate}%`],
      ['Term', `${offer.termMonths} months`], ['Monthly payment', money(offer.monthlyPayment)], ['Total payable', money(offer.totalPayable)],
      [offer.acceptedAt ? 'Accepted' : 'Expires', date(offer.acceptedAt || offer.expiresAt)]])}
    ${loan.status === 'OFFER_GENERATED' ? `<div class="actions">${expired ? '<p>This offer has expired.</p>' : actionButton('accept', 'Accept offer')}</div>` : ''}
  </section>`;
}

function schedulePanel(rows) {
  return `<section class="panel"><div class="section-head"><h2>Repayment schedule</h2><span class="muted">${rows.length} installments</span></div>
    ${rows.length ? `<div class="table-scroll"><table><thead><tr><th>#</th><th>Due</th><th>Principal</th><th>Interest</th><th>Total</th><th>Remaining</th><th>Status</th></tr></thead>
    <tbody>${rows.map(row => `<tr><td>${safe(row.installmentNumber)}</td><td>${date(row.dueDate)}</td>
    <td>${money(row.principalAmount)}</td><td>${money(row.interestAmount)}</td><td>${money(row.totalAmount)}</td>
    <td>${money(row.remainingPrincipal)}</td><td>${status(row.status === 'PENDING' ? 'Due' : row.status)}</td></tr>`).join('')}</tbody></table></div>` :
    '<p class="muted">The schedule is being prepared.</p>'}</section>`;
}

function historyPanel(history, id) {
  return `<section class="panel"><div class="section-head"><h2>Status history</h2></div>
    ${history.items.length ? `<ul class="timeline">${history.items.map(item => `<li><strong>${safe(statusLabels[item.newStatus] || item.newStatus)}</strong><small>${date(item.occurredAt)}</small></li>`).join('')}</ul>` :
    '<p class="muted">No status changes yet.</p>'}
    ${pagination(history, `/loan/${id}`)}</section>`;
}

function officerActions(loan) {
  if (loan.status === 'PENDING_MANUAL_REVIEW') return `<section class="panel"><div class="section-head"><h2>Manual decision</h2></div>
    <form class="form-stack" data-form="review">
      <label>Decision<select name="decision" required><option value="">Select a decision</option><option value="APPROVE">Approve</option><option value="REJECT">Reject</option></select></label>
      <label>Review notes<textarea name="notes" minlength="5" maxlength="1000" required></textarea></label>
      <p class="notice error" data-error role="alert"></p><button class="btn">Submit decision</button>
    </form></section>`;
  const actions = {
    PENDING: ['retry-scoring', 'Retry scoring'], SCORING_FAILED: ['retry-scoring', 'Retry scoring'],
    DISBURSED_FAILED: ['retry-disbursement', 'Retry disbursement'], ACTIVE: ['retry-notification', 'Retry notification']
  };
  return actions[loan.status] ? `<section class="panel"><h2>Recovery</h2><div class="actions">${actionButton(...actions[loan.status])}</div></section>` : '';
}

function customerActions(loan) {
  if (loan.status === 'OFFER_ACCEPTED') return `<section class="panel"><div class="section-head"><h2>Verify identity</h2></div>
    <form class="form-stack" data-form="kyc">
      <p class="muted">Use synthetic JPEG, PNG, or PDF files for this simulation.</p>
      ${[['selfie','Selfie'],['document_front','Document front'],['document_back','Document back']].map(([key,label]) =>
        `<label>${label}<input type="file" name="${key}" accept="image/jpeg,image/png,application/pdf" required></label>`).join('')}
      <p class="notice error" data-error role="alert"></p><button class="btn">Submit identity check</button>
    </form></section>`;
  if (loan.status === 'KYC_PASSED') return `<section class="panel"><h2>Sign documents</h2>
    <p class="muted">Confirm to complete simulated signing and start disbursement.</p>
    <div class="actions">${actionButton('sign', 'Sign documents')}</div></section>`;
  return '';
}

function detail(loan, officer, offer, schedule, history) {
  shell(`<div class="page-title"><a href="#/">← ${officer ? 'Review queue' : 'My loans'}</a>
    <h1>${safe(loan.purpose)}</h1>${status(loan.status)}</div>
    <div data-loan="${safe(loan.id)}" class="detail-grid">
      <div class="stack"><section class="panel"><div class="section-head"><h2>Application details</h2>
        ${actionButton('reload', 'Refresh status', 'outline')}</div>
        ${facts([['Requested amount', money(loan.amount)], ['Term', `${loan.termMonths} months`], ['Applied', date(loan.createdAt)],
        ...(officer ? [['Credit score', loan.creditScore ?? '—']] : [])])}
        <p class="muted actions">Loan ID ${safe(loan.id)}</p>
        <p class="notice error" role="alert" data-action-error></p>
      </section>
      ${officer ? officerActions(loan) : offerPanel(offer, loan) + customerActions(loan)}
      </div>
      ${history ? historyPanel(history, loan.id) : ''}
    </div>${schedule ? schedulePanel(schedule) : ''}`, officer);
}

function onceReady(current, callback) {
  if (current === view) callback();
}

async function render() {
  const current = ++view;
  clearTimeout(pollTimer);
  const piece = location.hash.slice(1) || location.pathname + location.search;
  const [route, query] = piece.split('?');
  const requestedPage = Number(new URLSearchParams(query).get('page') || 0);
  const page = Number.isSafeInteger(requestedPage) && requestedPage >= 0 && requestedPage <= 100000 ? requestedPage : 0;
  if (!session) {
    authentication(route === '/register');
    return;
  }
  const officer = staffRoles.includes(claims().role);
  shell('<p role="status">Loading workspace…</p>', officer, true);
  try {
    if (route === '/apply' && !officer) return applyPage();
    if (route.startsWith('/loan/')) {
      const id = route.slice(6);
      if (!uuidPattern.test(id)) throw new Error('Invalid loan ID.');
      const path = officer ? `${staffPath}/loans/${id}` : `${loansPath}/${id}`;
      const loan = await api(path);
      let offer, schedule, history;
      if (!officer) {
        const offerAvailable = ['OFFER_GENERATED', 'OFFER_ACCEPTED', 'KYC_PENDING', 'KYC_PASSED', 'KYC_FAILED',
          'PENDING_MANUAL_REVIEW', 'DOCUMENTS_SIGNED', 'APPROVED', 'DISBURSED', 'DISBURSED_FAILED', 'ACTIVE'].includes(loan.status);
        [offer, schedule, history] = await Promise.all([
          offerAvailable ? api(path + '/offer').catch(error => {
            if (error.status !== 404) throw error;
          }) : null,
          loan.status === 'ACTIVE' ? api(path + '/schedule') : null,
          api(path + `/history?page=${page}&size=10`)
        ]);
      }
      onceReady(current, () => {
        detail(loan, officer, offer, schedule, history);
        if (!officer && pending.includes(loan.status)) {
          detailPages.set(id, loan.status);
          poll(id, current, 0);
        }
      });
      return;
    }
    const list = officer ? `${staffPath}/review-queue` : loansPath;
    const data = await api(`${list}?page=${page}&size=10`);
    onceReady(current, () => overview(data, officer));
  } catch (error) {
    onceReady(current, () => shell(`<section class="panel stack"><p class="notice error" role="alert">${safe(error.message)}</p>
      ${actionButton('reload', 'Try again', 'outline')}<a href="#/">Back to workspace</a></section>`, officer));
  }
}

function poll(id, current, attempt) {
  if (attempt >= 16) return;
  pollTimer = setTimeout(async () => {
    if (current !== view || actionPending) {
      if (current === view) poll(id, current, attempt + 1);
      return;
    }
    try {
      const loan = await api(`${loansPath}/${id}`);
      if (current !== view) return;
      if (loan.status !== detailPages.get(id)) {
        notify(statusLabels[loan.status] || loan.status);
        void render();
        return;
      }
    } catch (error) {
      if (current !== view || error.status === 401) return;
      const message = root.querySelector('[data-action-error]');
      if (message) message.textContent = 'Automatic status checks paused. Use Refresh status to try again.';
      return;
    }
    poll(id, current, attempt + 1);
  }, 4000);
}

/** @param {HTMLFormElement} form */
async function performForm(form, current) {
  const fields = new FormData(form);
  const values = Object.fromEntries(Array.from(fields, ([name, value]) => [name, String(value)]));
  switch (form.dataset.form) {
    case 'login': {
      const tokens = await request('/auth/login', { method: 'POST', body: values });
      if (current !== view) break;
      saveSession(tokens);
      go('/');
      break;
    }
    case 'register':
      if (new TextEncoder().encode(values.password).length > 72) {
        throw new Error('Password must be at most 72 UTF-8 bytes.');
      }
      await request('/auth/register', { method: 'POST', body: values });
      if (current !== view) break;
      flash = 'Account created. Sign in with your new credentials.';
      go('/login');
      break;
    case 'apply': {
      const body = { amount: Number(values.amount), termMonths: Number(values.termMonths), purpose: values.purpose.trim() };
      const fingerprint = JSON.stringify(body);
      if (submittedLoan?.fingerprint !== fingerprint) submittedLoan = { fingerprint, key: crypto.randomUUID() };
      const loan = await api(loansPath, { method: 'POST', body, key: submittedLoan.key });
      submittedLoan = null;
      if (current === view) go(`/loan/${loan.id}`);
      break;
    }
    case 'lookup': {
      const id = values.id.trim();
      if (!uuidPattern.test(id)) throw new Error('Enter a valid loan UUID.');
      go(`/loan/${id}`);
      break;
    }
    case 'kyc':
    case 'review': {
      const id = root.querySelector('[data-loan]').getAttribute('data-loan');
      if (form.dataset.form === 'kyc') {
        for (const file of fields.values()) {
          if (!(file instanceof File) || !file.size || !['image/jpeg', 'image/png', 'application/pdf'].includes(file.type)) {
            throw new Error('Attach three nonempty JPEG, PNG, or PDF files.');
          }
          if (file.size > 5 * 1024 * 1024) throw new Error('Each identity file must be 5 MB or smaller.');
        }
        await api(`${loansPath}/${id}/kyc`, { method: 'POST', body: fields });
      } else {
        values.notes = values.notes.trim();
        if (values.notes.length < 5) throw new Error('Enter at least five characters of review notes.');
        await api(`${staffPath}/loans/${id}/review`, { method: 'PUT', body: values });
      }
      if (current === view) {
        flash = form.dataset.form === 'kyc' ? 'Identity check submitted.' : 'Review decision saved.';
        void render();
      }
      break;
    }
  }
}

root.addEventListener('submit', async event => {
  const form = event.target;
  if (!(form instanceof HTMLFormElement) || !form.matches('[data-form]')) return;
  event.preventDefault();
  if (actionPending) return;
  const current = view;
  const message = form.querySelector('[data-error]');
  const button = form.querySelector('button');
  actionPending = button.disabled = true;
  message.textContent = '';
  try {
    await performForm(form, current);
  } catch (error) {
    const fields = Object.entries(error.fields || {}).map(([key, value]) => `${key}: ${value}`);
    message.textContent = [error.message, ...fields].join(' ');
  } finally {
    actionPending = button.disabled = false;
  }
});

root.addEventListener('click', async event => {
  if (!(event.target instanceof Element)) return;
  const button = event.target.closest('[data-action]');
  if (!(button instanceof HTMLButtonElement)) return;
  const action = button.dataset.action;
  if (action === 'logout') return signOut();
  if (action === 'reload') return void render();
  if (actionPending) return;
  const id = root.querySelector('[data-loan]').getAttribute('data-loan');
  const current = view;
  const message = root.querySelector('[data-action-error]');
  const paths = { accept: `${loansPath}/${id}/offer/accept`, sign: `${loansPath}/${id}/sign` };
  actionPending = button.disabled = true;
  message.textContent = '';
  try {
    await api(paths[action] || `${staffPath}/loans/${id}/${action}`, { method: 'POST' });
    if (current === view) {
      flash = action === 'accept' ? 'Offer accepted.' : action === 'sign' ? 'Documents signed.' : 'Retry queued.';
      void render();
    }
  } catch (error) {
    message.textContent = error.message;
  } finally {
    actionPending = button.disabled = false;
  }
});

addEventListener('hashchange', () => void render());
void render();
