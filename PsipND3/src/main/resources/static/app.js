const byId = id => document.getElementById(id);
const priorityLabels = { LOW: 'Žemas', MEDIUM: 'Vidutinis', HIGH: 'Aukštas' };
const dateFormat = new Intl.DateTimeFormat('lt-LT', {
  timeZone: 'Europe/Vilnius', year: 'numeric', month: '2-digit', day: '2-digit',
  hour: '2-digit', minute: '2-digit', hourCycle: 'h23'
});
let tasks = [];
let token = null;

function localInput(instant) {
  const parts = Object.fromEntries(dateFormat.formatToParts(new Date(instant)).map(p => [p.type, p.value]));
  return `${parts.year}-${parts.month}-${parts.day}T${parts.hour}:${parts.minute}`;
}
function showMessage(message, error = false) {
  byId('message').textContent = message;
  byId('editor-error').textContent = error && byId('task-dialog').open ? message : '';
  byId('message').className = error ? 'error' : '';
}
async function api(path, method = 'GET', body) {
  let response;
  let data;
  try {
    response = await fetch(`/api${path}`, {
      method, headers: { 'Content-Type': 'application/json', 'X-Workspace': byId('context').value,
        ...(token ? { Authorization: 'Bearer ' + token } : {}) },
      body: body === undefined ? undefined : JSON.stringify(body)
    });
    const text = await response.text();
    data = text ? JSON.parse(text) : null;
  } catch {
    throw new Error('Nepavyko susisiekti su serveriu arba perskaityti atsakymo. Patikrinkite, ar programa paleista.');
  }
  if (response.status === 401 && token) logout();
  if (response.status === 403 && !path.startsWith('/auth/')) clearWorkspace();
  if (!response.ok) throw new Error(data?.message || 'Užklausos įvykdyti nepavyko. Patikrinkite įvestį.');
  return data;
}
async function perform(action) {
  document.querySelectorAll('button, input, select').forEach(e => e.disabled = true);
  try { await action(); } catch (error) { showMessage(error.message || 'Nepavyko susisiekti su serveriu.', true); }
  finally { document.querySelectorAll('button, input, select').forEach(e => e.disabled = false); }
}
function row(target, values, actions = []) {
  const tr = document.createElement('tr');
  for (const value of values) {
    const td = document.createElement('td');
    td.textContent = value;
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
  const title = id => `${id} – ${tasks.find(t => t.id === id)?.title || 'Ankstesnė užduotis'}`;
  for (const session of schedule.sessions) {
    row('sessions', [title(session.taskId), dateFormat.format(new Date(session.start)),
      dateFormat.format(new Date(session.end)), (Date.parse(session.end) - Date.parse(session.start)) / 60000]);
  }
  for (const item of schedule.unscheduled) row('unscheduled', [title(item.taskId), item.minutes,
    item.minutes === 0 ? 'Visas darbas suplanuotas.' : item.reasons.join(' ')]);
  byId('schedule-state').textContent = schedule.stale
    ? 'Įvestis pakeista. Rodomas ankstesnis išsaugotas grafikas; perskaičiuokite.'
    : schedule.planningStart
      ? `Išsaugoto grafiko pradžia: ${dateFormat.format(new Date(schedule.planningStart))}; laikotarpis: ${schedule.horizonDays} d.`
      : 'Grafiko dar nėra. Paspauskite „Apskaičiuoti / perskaičiuoti“.';
}
async function refresh() {
  const [context, currentTasks, availability, schedule] = await Promise.all([
    api('/context'), api('/tasks'), api('/availability'), api('/schedule')
  ]);
  tasks = currentTasks;
  byId('settings').textContent = `${context.name}; naudotojas ${context.userId}. Europe/Vilnius. ` +
    `Sesija iki ${context.settings.sessionMaxMinutes} min., pertrauka ${context.settings.breakMinutes} min., ` +
    `dienos darbo limitas ${context.settings.dailyLimitMinutes} min. LOW < MEDIUM < HIGH.`;
  const owner = context.role === 'OWNER';
  byId('reset').hidden = !context.demo;
  byId('membership').hidden = !owner;
  byId('settings-form').hidden = !owner;
  byId('session-max').value = context.settings.sessionMaxMinutes;
  byId('break').value = context.settings.breakMinutes;
  byId('daily-limit').value = context.settings.dailyLimitMinutes;
  byId('members').replaceChildren();
  if (owner) {
    for (const member of await api('/members')) {
      const actions = member.role === 'MEMBER' ? [['Pašalinti narį', async () => {
        await api('/members/' + member.userId, 'DELETE'); await refresh();
      }]] : [];
      row('members', [member.username, member.role === 'OWNER' ? 'Savininkas' : 'Narys'], actions);
    }
  }
  renderTasks();
  byId('availability').replaceChildren();
  for (const interval of availability) row('availability', [interval.id, dateFormat.format(new Date(interval.start)),
    dateFormat.format(new Date(interval.end))], [
    ['Keisti', async () => {
      byId('availability-id').value = interval.id;
      byId('available-start').value = localInput(interval.start); byId('available-end').value = localInput(interval.end);
    }],
    ['Pašalinti', async () => { await api(`/availability/${interval.id}`, 'DELETE'); clearForms(); await refresh(); showMessage('Intervalas pašalintas. Perskaičiuokite grafiką.'); }]
  ]);
  renderSchedule(schedule);
  byId('workspace').hidden = false;
  showPage(activePage);
}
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
    renderSchedule(result); showMessage('Grafikas apskaičiuotas ir išsaugotas.');
  });
});
function clearWorkspace() {
  byId('workspace').hidden = true;
  tasks = [];
  byId('task-dialog').close();
  byId('agenda-list').replaceChildren();
  byId('account').classList.remove('inactive');
  for (const id of ['tasks','availability','sessions','unscheduled','members','settings','schedule-state']) byId(id).replaceChildren();
  clearForms();
  byId('plan-form').reset();
  byId('member-form').reset();
  byId('settings-form').reset();
}
function logout() {
  token = null;
  activePage = 'tasks';
  clearWorkspace();
  byId('context').replaceChildren();
  byId('identity').textContent = '';
  byId('auth-form').reset();
  byId('account').hidden = true;
  byId('sign-in').hidden = false;
  showMessage('Atsijungėte.');
}
async function loadSpaces(previous = byId('context').value) {
  clearWorkspace();
  byId('space-choice').hidden = true;
  const spaces = await api('/workspaces');
  byId('context').replaceChildren(...spaces.map(space => new Option(space.name, space.key)));
  byId('personal-space').textContent = spaces.length ? 'Mano asmeninė erdvė' : 'Sukurti savo erdvę';
  if (!spaces.length) {
    showMessage('Sukurkite savo erdvę ir pradėkite planuoti. Jei savininkas jus pridėjo prie bendros erdvės, spauskite „Atnaujinti erdves“.');
    return;
  }
  byId('space-choice').hidden = false;
  if (spaces.some(space => space.key === previous)) byId('context').value = previous;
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
    byId('sign-in').hidden = true;
    byId('account').hidden = false;
    await loadSpaces();
  });
});
byId('logout').addEventListener('click', logout);
byId('reload-spaces').addEventListener('click', () => perform(loadSpaces));
byId('personal-space').addEventListener('click', () => perform(async () => {
  const space = await api('/workspaces/personal', 'PUT');
  activePage = 'tasks';
  await loadSpaces(space.key);
}));
byId('context').addEventListener('change', () => perform(async () => {
  clearWorkspace(); await refresh(); showMessage('');
}));
byId('settings-form').addEventListener('submit', event => {
  event.preventDefault();
  perform(async () => {
    await api('/settings', 'PUT', {sessionMaxMinutes: Number(byId('session-max').value),
      breakMinutes: Number(byId('break').value), dailyLimitMinutes: Number(byId('daily-limit').value)});
    await refresh(); showMessage('Nustatymai išsaugoti. Perskaičiuokite grafiką.');
  });
});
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
    const edit = document.createElement('button');
    edit.type = 'button';
    const name = document.createElement('strong');
    name.textContent = task.title;
    const meta = document.createElement('small');
    meta.textContent = dateFormat.format(new Date(task.deadline)) + ' · ' + priorityLabels[task.priority] + ' · ' + task.remainingMinutes + ' min.';
    edit.append(name, meta);
    edit.onclick = () => editTask(task);
    const remove = document.createElement('button');
    remove.type = 'button';
    remove.textContent = 'Pašalinti';
    remove.onclick = () => perform(async () => {
      await api('/tasks/' + task.id, 'DELETE');
      await refresh();
      showMessage('Užduotis pašalinta. Perskaičiuokite grafiką.');
    });
    card.append(edit, remove);
    section.append(card);
  }
  container.append(section);
}

function renderTasks() {
  const today = localInput(new Date()).slice(0, 10);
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
document.querySelectorAll('[data-target]').forEach(button => button.onclick = () => {
  showPage(button.dataset.target);
  window.scrollTo(0, 0);
});
