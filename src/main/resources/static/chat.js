import {populateModels, selectBase} from './catalog.js';
const el = id => document.getElementById(id);
const dialog = document.querySelector('dialog');
const agent = el('agent');
let base, session, agents, current, editing;

async function api(path, body) {
  const res = await fetch('/api/' + path, body && {
    method: 'POST',
    headers: {'Content-Type': 'application/json', 'X-CSRF-TOKEN': session.csrf},
    body: JSON.stringify(body)
  });
  if (res.redirected) location.reload();
  if (!res.ok) throw new Error('Requête refusée');
  return res;
}

function show(text, type = '') {
  const p = document.createElement('p');
  p.className = type;
  p.textContent = text;
  el('thread').append(p);
  el('thread').scrollTop = el('thread').scrollHeight;
  return p;
}

function reset(id = null) {
  current = id;
  el('edit').disabled = !agent.value;
  const preferred = agents.find(a => a.id === agent.value)?.model;
  el('replyModel').value = session.models.includes(preferred) ? preferred : session.models[0];
  el('thread').replaceChildren();
  el('message').value = '';
  el('status').textContent = '';
  for (const button of el('list').children) button.classList.toggle('active', button.id === id);
  if (!id) show('Nouvelle conversation avec ' + agent.selectedOptions[0].textContent);
}

async function busy(action) {
  document.querySelector('main').inert = true;
  try {
    await action();
  } catch {
    el('status').textContent = 'Échec de la requête. Rechargez la conversation avant de réessayer.';
  } finally {
    document.querySelector('main').inert = false;
  }
}

async function refreshList() {
  const chats = await (await api('conversations')).json();
  el('list').replaceChildren();
  for (const chat of chats.filter(c => c.baseKey === base)) {
    const button = document.createElement('button');
    button.id = chat.id;
    button.textContent = chat.title;
    button.classList.toggle('active', chat.id === current);
    button.onclick = () => busy(async () => {
      const turns = await (await api('conversations/' + chat.id)).json();
      agent.value = chat.agentId ?? '';
      reset(chat.id);
      for (const turn of turns) {
        show(turn.question, 'question');
        show(turn.answer);
      }
    });
    el('list').append(button);
  }
}

async function refreshAgents(id = '') {
  agents = (await (await api('agents')).json()).filter(a => a.base === base);
  agent.replaceChildren(new Option('Agent officiel', ''));
  for (const profile of agents) agent.add(new Option(profile.name, profile.id));
  agent.value = id;
  reset();
}

function configure(profile) {
  editing = profile?.id;
  el('name').value = profile?.name ?? '';
  el('instructions').value = profile?.instructions ?? '';
  el('model').value = profile?.model ?? session.models[0];
  for (const box of el('skills').querySelectorAll('input')) {
    box.checked = !profile || profile.skills.includes(box.value);
  }
  el('error').textContent = '';
  dialog.showModal();
}

el('create').onclick = () => configure();
el('edit').onclick = () => configure(agents.find(a => a.id === agent.value));
el('cancel').onclick = () => dialog.close();
agent.onchange = el('new').onclick = () => reset();
el('profile').onsubmit = async event => {
  event.preventDefault();
  event.submitter.disabled = true;
  try {
    const saved = await (await api('agents', {
      base, id: editing, name: el('name').value, instructions: el('instructions').value,
      model: el('model').value, skills: [...el('skills').querySelectorAll(':checked')].map(box => box.value)
    })).json();
    await refreshAgents(saved.id);
    dialog.close();
  } catch {
    el('error').textContent = 'Enregistrement impossible. Vérifiez le nom et le modèle.';
  } finally {
    event.submitter.disabled = false;
  }
};

el('chat').onsubmit = event => {
  event.preventDefault();
  const message = el('message').value.trim();
  if (!message) return;
  busy(async () => {
    if (!current) el('thread').replaceChildren();
    show(message, 'question');
    const reply = show('');
    el('status').textContent = 'Réponse en cours…';
    const response = await api('chat/stream', {base, message, model: el('replyModel').value, agentId: agent.value || null, conversationId: current});
    let buffer = '';
    for await (const chunk of response.body.pipeThrough(new TextDecoderStream())) {
      const lines = (buffer + chunk).split('\n');
      buffer = lines.pop();
      for (const line of lines) {
        const part = JSON.parse(line);
        if (part.error) throw new Error(part.error);
        if (part.conversationId) {
          current = part.conversationId;
          reply.textContent = part.answer;
          el('message').value = '';
          el('status').textContent = part.loadedSkills.length ? 'Compétences : ' + part.loadedSkills.join(', ') : '';
          await refreshList();
          return;
        }
        reply.append(part.delta);
        el('thread').scrollTop = el('thread').scrollHeight;
      }
    }
    throw new Error('Flux interrompu');
  });
};

await busy(async () => {
  session = await (await api('session')).json();
  base = selectBase(session.bases);
  el('user').textContent = session.user;
  populateModels(el('model'), session.models);
  populateModels(el('replyModel'), session.models);
  const config = await (await api('config?base=' + base)).json();
  for (const name of Object.keys(config.skills)) {
    const label = document.createElement('label');
    const box = document.createElement('input');
    box.type = 'checkbox';
    box.value = name;
    label.append(box, name);
    el('skills').append(label);
  }
  await refreshAgents();
  await refreshList();
});
