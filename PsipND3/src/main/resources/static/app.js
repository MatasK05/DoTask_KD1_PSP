const byId = id => document.getElementById(id);
const priorityLabels = { LOW: 'Žemas', MEDIUM: 'Vidutinis', HIGH: 'Aukštas' };
const dateFormat = new Intl.DateTimeFormat('lt-LT', {
  timeZone: 'Europe/Vilnius', year: 'numeric', month: '2-digit', day: '2-digit',
  hour: '2-digit', minute: '2-digit', hourCycle: 'h23'
});
const dayFormat = new Intl.DateTimeFormat('lt-LT', { timeZone: 'Europe/Vilnius', dateStyle: 'long' });
const clockFormat = new Intl.DateTimeFormat('lt-LT', { timeZone: 'Europe/Vilnius', timeStyle: 'short' });
let tasks = [];
let token = null;
let canEditPlan = false;
let planVersion = null;
let refreshId = 0;
let busy = false;
let checkingVersion = false;
let settingsEdited = false;
let planInputsEdited = false;

function localInput(instant) {
  const parts = Object.fromEntries(dateFormat.formatToParts(new Date(instant)).map(p => [p.type, p.value]));
  return `${parts.year}-${parts.month}-${parts.day}T${parts.hour}:${parts.minute}`;
}
function showMessage(message, error = false) {
  byId('message').textContent = message;
  byId('editor-error').textContent = error && byId('task-dialog').open ? message : '';
  byId('space-error').textContent = error && byId('space-dialog').open ? message : '';
  byId('message').className = error ? 'error' : '';
}
async function api(path, method = 'GET', body) {
  const session = token, space = byId('context').value, view = byId('plan-view').value;
  let response;
  let data;
  try {
    response = await fetch(`/api${path}`, {
      method, headers: { 'Content-Type': 'application/json', 'X-Workspace': space, 'X-Plan-View': view,
        ...(session ? { Authorization: 'Bearer ' + session } : {}) },
      body: body === undefined ? undefined : JSON.stringify(body)
    });
    const text = await response.text();
    data = text ? JSON.parse(text) : null;
  } catch {
    throw new Error('Nepavyko susisiekti su serveriu arba perskaityti atsakymo. Patikrinkite, ar programa paleista.');
  }
  if (response.status === 401 && session && session === token) logout();
  if (response.status === 403 && session === token && space === byId('context').value && view === byId('plan-view').value && !path.startsWith('/auth/')) {
    if (method === 'GET') clearWorkspace();
    else {
      byId('task-dialog').close();
      clearForms();
      await refresh();
    }
  }
  if (!response.ok) throw new Error(data?.message || 'Užklausos įvykdyti nepavyko. Patikrinkite įvestį.');
  return data;
}
async function perform(action) {
  if (busy) return;
  busy = true;
  refreshId++;
  document.querySelectorAll('button, input, select').forEach(e => e.disabled = true);
  try { await action(); } catch (error) { showMessage(error.message || 'Nepavyko susisiekti su serveriu.', true); }
  finally {
    busy = false;
    document.querySelectorAll('button, input, select').forEach(e => e.disabled = false);
  }
}
function row(target, values, actions = []) {
  const tr = document.createElement('tr');
  for (const value of values) {
    const td = document.createElement('td');
    if (value instanceof Node) td.append(value);
    else td.textContent = value;
    tr.append(td);
  }
  if (actions.length) {
    const td = document.createElement('td');
    for (const [label, action] of actions) {
      const button = document.createElement('button');
      button.type = 'button'; button.textContent = label;
      button.addEventListener('click', () => perform(action));
      td.append(button);
    }
    tr.append(td);
  }
  byId(target).append(tr);
}
function clearForms() {
  byId('task-form').reset(); byId('task-id').value = '';
  byId('availability-form').reset(); byId('availability-id').value = '';
}
function renderSchedule(schedule) {
  byId('sessions').replaceChildren(); byId('unscheduled').replaceChildren();
  const taskNames = new Map(tasks.map(task => [task.id, task.title]));
  const name = id => taskNames.get(id) || 'Ankstesnė užduotis';
  const title = id => `${id} – ${name(id)}`;
  for (const session of schedule.sessions) {
    row('sessions', [title(session.taskId), dateFormat.format(new Date(session.start)),
      dateFormat.format(new Date(session.end)), (Date.parse(session.end) - Date.parse(session.start)) / 60000]);
  }
  for (const item of schedule.unscheduled) row('unscheduled', [title(item.taskId), item.minutes,
    item.minutes === 0 ? 'Visas darbas suplanuotas.' : item.reasons.join(' ')]);
  const stale = Boolean(schedule.planningStart && schedule.stale);
  if (schedule.planningStart && !planInputsEdited) {
    byId('planning-start').value = localInput(schedule.planningStart);
    byId('horizon').value = schedule.horizonDays;
  }
  let state = canEditPlan ? 'Grafiko dar nėra. Paspauskite „Apskaičiuoti / perskaičiuoti“.' : 'Erdvės grafikas dar nesudarytas.';
  if (stale) state = 'Įvestis pakeista. Rodomas ankstesnis išsaugotas grafikas.';
  else if (schedule.planningStart) state = `Grafikas nuo ${dateFormat.format(new Date(schedule.planningStart))} · ${schedule.horizonDays} d.`;
  byId('schedule-state').textContent = state;
  byId('schedule-state').classList.toggle('stale', stale);

  const preview = byId('preview-sessions');
  preview.replaceChildren();
  byId('preview-note').textContent = schedule.sessions.length
    ? (stale ? 'Rodomas ankstesnis grafikas.' : '')
    : 'Suplanuotų sesijų nėra.';
  for (const slot of schedule.sessions.slice(0, 3)) {
    const item = document.createElement('li');
    const range = document.createElement('small');
    const start = new Date(slot.start), end = new Date(slot.end);
    const sameDay = dayFormat.format(start) === dayFormat.format(end);
    range.textContent = dateFormat.format(start) + ' – ' + (sameDay ? clockFormat : dateFormat).format(end);
    const taskName = document.createElement('strong');
    taskName.textContent = name(slot.taskId);
    item.append(range, taskName);
    preview.append(item);
  }
}
function memberPermission(member, owner) {
  if (member.role === 'OWNER') return 'Gali redaguoti';
  if (!owner) return member.canEditPlan ? 'Gali redaguoti' : 'Tik peržiūra';
  const label = document.createElement('label');
  label.className = 'checkbox';
  const input = document.createElement('input');
  input.type = 'checkbox';
  input.checked = member.canEditPlan;
  input.setAttribute('aria-label', member.username + ' – gali redaguoti erdvės planą');
  input.onchange = () => {
    const allowed = input.checked;
    perform(async () => {
      try {
        await api('/members/' + member.userId + '/permission', 'PUT', {canEditPlan: allowed});
      } catch (error) {
        input.checked = member.canEditPlan;
        throw error;
      }
      await refresh();
      showMessage('Nario teisės išsaugotos.');
    });
  };
  label.append(input, 'Gali redaguoti');
  return label;
}

async function refresh() {
  const request = ++refreshId;
  const context = await api('/context');
  if (request !== refreshId) return;
  const [currentTasks, availability, schedule, members] = await Promise.all([
    api('/tasks'), api('/availability'), api('/schedule'), api('/members')
  ]);
  if (request !== refreshId) return;
  planVersion = context.version;
  tasks = currentTasks;
  byId('current-space').textContent = context.name;
  byId('settings').textContent =
    `Sesija iki ${context.settings.sessionMaxMinutes} min., pertrauka ${context.settings.breakMinutes} min., ` +
    `dienos darbo limitas ${context.settings.dailyLimitMinutes} min.`;
  const owner = context.role === 'OWNER';
  canEditPlan = context.canEditPlan;
  if (!canEditPlan && byId('task-dialog').open) {
    byId('task-dialog').close();
    clearForms();
    showMessage('Savininkas pakeitė jūsų teises. Erdvės planą galite tik peržiūrėti.');
  }
  byId('plan-controls').hidden = !context.canSwitchPlan;
  byId('plan-access').textContent = canEditPlan ? 'Galite redaguoti' : 'Tik peržiūra';
  byId('task-heading').textContent = context.sharedPlan ? 'Erdvės užduotys' : 'Mano užduotys';
  byId('schedule-heading').textContent = context.sharedPlan ? 'Erdvės darbo grafikas' : 'Darbo grafikas';
  for (const id of ['new-task', 'planner', 'availability-form', 'availability-actions']) byId(id).hidden = !canEditPlan;
  const sharedSpace = context.sharedPlan || context.canSwitchPlan;
  byId('invite-note').hidden = !owner || !sharedSpace;
  byId('member-permission').hidden = !sharedSpace;
  byId('reset').hidden = !context.demo;
  byId('member-form').hidden = !owner;
  byId('member-actions').hidden = !owner;
  byId('settings-form').hidden = !owner;
  if (!settingsEdited) {
    byId('session-max').value = context.settings.sessionMaxMinutes;
    byId('break').value = context.settings.breakMinutes;
    byId('daily-limit').value = context.settings.dailyLimitMinutes;
  }
  byId('members').replaceChildren();
  for (const member of members) {
    const actions = owner && member.role === 'MEMBER' ? [['Pašalinti narį', async () => {
      await api('/members/' + member.userId, 'DELETE'); await refresh();
    }]] : [];
    const cells = [member.username, member.role === 'OWNER' ? 'Savininkas' : 'Narys'];
    if (sharedSpace) cells.push(memberPermission(member, owner));
    row('members', cells, actions);
  }
  renderTasks();
  byId('availability').replaceChildren();
  for (const interval of availability) row('availability', [interval.id, dateFormat.format(new Date(interval.start)),
    dateFormat.format(new Date(interval.end))], canEditPlan ? [
    ['Keisti', async () => {
      byId('availability-id').value = interval.id;
      byId('available-start').value = localInput(interval.start); byId('available-end').value = localInput(interval.end);
    }],
    ['Pašalinti', async () => { await api(`/availability/${interval.id}`, 'DELETE'); clearForms(); await refresh(); showMessage('Intervalas pašalintas. Perskaičiuokite grafiką.'); }]
  ] : []);
  renderSchedule(schedule);
  byId('workspace').hidden = false;
  byId('site-nav').hidden = false;
  showPage(activePage);
}

async function checkForChanges() {
  if (document.hidden || !planVersion || busy || checkingVersion) return;
  const current = planVersion;
  checkingVersion = true;
  try {
    const version = await api('/plan-version');
    if (busy || current !== planVersion) return;
    if (current.plan !== version.plan || current.members !== version.members) await refresh();
  } catch (error) {
    if (!planVersion && token) showMessage(error.message, true);
  } finally { checkingVersion = false; }
}
window.setInterval(checkForChanges, 3000);
document.addEventListener('visibilitychange', checkForChanges);
byId('task-form').addEventListener('submit', event => {
  event.preventDefault();
  perform(async () => {
    const id = byId('task-id').value;
    await api(`/tasks${id ? '/' + id : ''}`, id ? 'PUT' : 'POST', {
      title: byId('title').value, deadline: byId('deadline').value, priority: byId('priority').value,
      remainingMinutes: Number(byId('remaining').value), done: byId('done').checked
    });
    byId('task-dialog').close(); clearForms(); await refresh(); showMessage('Užduotis išsaugota. Perskaičiuokite grafiką.');
  });
});
byId('availability-form').addEventListener('submit', event => {
  event.preventDefault();
  perform(async () => {
    const id = byId('availability-id').value;
    await api(`/availability${id ? '/' + id : ''}`, id ? 'PUT' : 'POST', {
      start: byId('available-start').value, end: byId('available-end').value
    });
    clearForms(); await refresh(); showMessage('Laisvas laikas išsaugotas. Perskaičiuokite grafiką.');
  });
});
byId('plan-form').addEventListener('submit', event => {
  event.preventDefault();
  perform(async () => {
    const result = await api('/plan', 'POST', { planningStart: byId('planning-start').value, horizonDays: Number(byId('horizon').value) });
    planInputsEdited = false;
    renderSchedule(result); showMessage('Grafikas apskaičiuotas ir išsaugotas.');
  });
});
byId('plan-form').addEventListener('input', () => { planInputsEdited = true; });
function clearWorkspace() {
  refreshId++;
  planVersion = null;
  settingsEdited = false;
  planInputsEdited = false;
  byId('workspace').hidden = true;
  byId('site-nav').hidden = true;
  tasks = [];
  byId('task-dialog').close();
  byId('space-dialog').close();
  byId('agenda-list').replaceChildren();
  byId('account').classList.remove('inactive');
  for (const id of ['tasks','availability','sessions','unscheduled','members','settings','schedule-state',
    'preview-note','preview-sessions','current-space']) byId(id).replaceChildren();
  clearForms();
  byId('plan-form').reset();
  byId('member-form').reset();
  byId('settings-form').reset();
}
function logout() {
  token = null;
  activePage = 'tasks';
  clearWorkspace();
  byId('plan-view').value = 'workspace';
  byId('context').replaceChildren();
  byId('identity').textContent = '';
  byId('initial').textContent = '';
  byId('profile').hidden = true;
  byId('auth-form').reset();
  byId('account').hidden = true;
  byId('sign-in').hidden = false;
  showMessage('Atsijungėte.');
}
async function loadSpaces(previous = byId('context').value) {
  const oldKey = byId('context').value;
  clearWorkspace();
  byId('space-choice').hidden = true;
  const spaces = await api('/workspaces');
  byId('context').replaceChildren(...spaces.map(space => new Option(space.name, space.key)));
  byId('personal-space').textContent = spaces.length ? 'Mano asmeninė erdvė' : 'Sukurti asmeninę erdvę';
  if (!spaces.length) {
    showMessage('Sukurkite savo erdvę ir pradėkite planuoti. Jei savininkas jus pridėjo prie bendros erdvės, spauskite „Atnaujinti erdves“.');
    return;
  }
  byId('space-choice').hidden = false;
  if (spaces.some(space => space.key === previous)) byId('context').value = previous;
  if (byId('context').value !== oldKey) byId('plan-view').value = 'workspace';
  await refresh();
  showMessage('');
}
byId('auth-form').addEventListener('submit', event => {
  event.preventDefault();
  const register = event.submitter?.value === 'register';
  perform(async () => {
    const credentials = { username: byId('username').value, password: byId('password').value };
    if (register) {
      await api('/auth/register', 'POST', credentials);
      byId('password').value = '';
      showMessage('Paskyra sukurta. Prisijunkite savo vardu.');
      return;
    }
    const session = await api('/auth/login', 'POST', credentials);
    token = session.token;
    byId('auth-form').reset();
    byId('identity').textContent = credentials.username;
    byId('initial').textContent = credentials.username.trim().charAt(0).toUpperCase();
    byId('profile').hidden = false;
    byId('sign-in').hidden = true;
    byId('account').hidden = false;
    await loadSpaces();
  });
});
byId('logout').addEventListener('click', logout);
byId('reload-spaces').addEventListener('click', () => perform(loadSpaces));
byId('new-space').addEventListener('click', () => {
  byId('space-form').reset();
  byId('space-error').textContent = '';
  byId('space-dialog').showModal();
});
byId('cancel-space').addEventListener('click', () => byId('space-dialog').close());
byId('space-form').addEventListener('submit', event => {
  event.preventDefault();
  perform(async () => {
    const space = await api('/workspaces', 'POST', {name: byId('space-name').value});
    byId('space-dialog').close();
    activePage = 'space';
    await loadSpaces(space.key);
    showMessage('Sukurta erdvė „' + space.name + '“.');
  });
});
byId('personal-space').addEventListener('click', () => perform(async () => {
  const space = await api('/workspaces/personal', 'PUT');
  activePage = 'tasks';
  await loadSpaces(space.key);
}));
byId('context').addEventListener('change', () => perform(async () => {
  byId('plan-view').value = 'workspace';
  clearWorkspace(); await refresh(); showMessage('');
}));
byId('plan-view').addEventListener('change', () => perform(async () => {
  clearWorkspace(); await refresh(); showMessage('');
}));
byId('settings-form').addEventListener('submit', event => {
  event.preventDefault();
  perform(async () => {
    await api('/settings', 'PUT', {sessionMaxMinutes: Number(byId('session-max').value),
      breakMinutes: Number(byId('break').value), dailyLimitMinutes: Number(byId('daily-limit').value)});
    settingsEdited = false;
    await refresh(); showMessage('Nustatymai išsaugoti. Perskaičiuokite grafiką.');
  });
});
byId('settings-form').addEventListener('input', () => { settingsEdited = true; });
byId('member-form').addEventListener('submit', event => {
  event.preventDefault();
  perform(async () => {
    await api('/members', 'POST', {username: byId('member-name').value});
    byId('member-form').reset(); await refresh(); showMessage('Narystė išsaugota.');
  });
});
byId('reset').addEventListener('click', () => perform(async () => {
  await api('/demo/reset', 'POST'); clearForms(); byId('planning-start').value = '2026-10-05T18:00';
  byId('horizon').value = 3; await refresh(); showMessage('Atkurta tik pasirinkto kliento demo įvestis ir apskaičiuotas grafikas.');
}));
byId('cancel-availability').addEventListener('click', () => { byId('availability-form').reset(); byId('availability-id').value = ''; });

let activePage = 'tasks';

function showPage(page) {
  activePage = page;
  byId('account').classList.toggle('inactive', page !== 'space');
  document.querySelectorAll('[data-page]').forEach(section =>
    section.classList.toggle('inactive', section.dataset.page !== page));
  document.querySelectorAll('[data-target]').forEach(button =>
    button.setAttribute('aria-current', button.dataset.target === page ? 'page' : 'false'));
}

function editTask(task) {
  byId('task-form').reset();
  byId('task-id').value = task?.id ?? '';
  byId('editor-heading').textContent = task ? 'Užduoties redagavimas' : 'Nauja užduotis';
  if (task) {
    byId('title').value = task.title;
    byId('deadline').value = localInput(task.deadline);
    byId('priority').value = task.priority;
    byId('remaining').value = task.remainingMinutes;
    byId('done').checked = task.done;
  }
  byId('editor-error').textContent = '';
  byId('task-dialog').showModal();
}

function taskGroup(container, heading, items, kind) {
  const section = document.createElement('section');
  section.className = 'task-group ' + kind;
  const title = document.createElement('h2');
  title.textContent = heading;
  const count = document.createElement('span');
  count.className = 'count';
  count.textContent = items.length;
  title.append(count);
  section.append(title);
  if (!items.length) {
    const empty = document.createElement('p');
    empty.className = 'empty';
    empty.textContent = 'Užduočių nėra.';
    section.append(empty);
  }
  for (const task of items) {
    const card = document.createElement('article');
    const edit = document.createElement(canEditPlan ? 'button' : 'div');
    const name = document.createElement('strong');
    name.textContent = task.title;
    const meta = document.createElement('small');
    meta.textContent = dateFormat.format(new Date(task.deadline)) + ' · ' + priorityLabels[task.priority] + ' · ' + task.remainingMinutes + ' min.';
    edit.append(name, meta);
    card.append(edit);
    section.append(card);
    if (!canEditPlan) continue;
    edit.type = 'button';
    edit.onclick = () => editTask(task);
    const remove = document.createElement('button');
    remove.type = 'button';
    remove.textContent = 'Pašalinti';
    remove.onclick = () => perform(async () => {
      await api('/tasks/' + task.id, 'DELETE');
      await refresh();
      showMessage('Užduotis pašalinta. Perskaičiuokite grafiką.');
    });
    card.append(remove);
  }
  container.append(section);
}

function renderTasks() {
  const now = new Date();
  const today = localInput(now).slice(0, 10);
  byId('today-label').textContent = dayFormat.format(now);
  const groups = [[], [], [], []];
  const dates = new Map();
  for (const task of [...tasks].sort((a, b) => Date.parse(a.deadline) - Date.parse(b.deadline))) {
    const date = localInput(task.deadline).slice(0, 10);
    groups[task.done ? 3 : date < today ? 0 : date === today ? 1 : 2].push(task);
    if (!dates.has(date)) dates.set(date, []);
    dates.get(date).push(task);
  }
  const list = byId('tasks');
  list.replaceChildren();
  ['Vėluoja', 'Šiandien', 'Vėliau', 'Atliktos'].forEach((heading, i) =>
    taskGroup(list, heading, groups[i], ['overdue', '', '', 'done'][i]));
  const dateInput = byId('agenda-date');
  dateInput.value ||= today;
  byId('agenda-list').replaceChildren();
  taskGroup(byId('agenda-list'), 'Pasirinktos dienos užduotys', dates.get(dateInput.value) || [], '');
}

byId('agenda-date').onchange = renderTasks;
byId('new-task').onclick = () => editTask(null);
byId('cancel-task').onclick = () => byId('task-dialog').close();
function navigate(page) {
  showPage(page);
  window.scrollTo(0, 0);
  perform(page === 'space' ? loadSpaces : refresh);
}
byId('open-agenda').onclick = () => navigate('agenda');
document.querySelectorAll('[data-target]').forEach(button => button.onclick = () => navigate(button.dataset.target));
