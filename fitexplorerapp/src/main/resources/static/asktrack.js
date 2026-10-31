(() => {
  const form = document.getElementById('chatForm');
  const input = document.getElementById('questionInput');
  const sendButton = document.getElementById('sendButton');
  const conversation = document.getElementById('conversation');
  const welcome = document.getElementById('welcome');
  const loading = document.getElementById('loadingState');
  const errorMessage = document.getElementById('errorMessage');
  const connectionState = document.getElementById('connectionState');
  const connectionLabel = document.getElementById('connectionLabel');
  const suggestionButtons = [...document.querySelectorAll('.suggestion')];
  const messages = [];
  let configured = false;
  let busy = false;

  function redirectToLogin(response) {
    if (response.status === 401 || (response.redirected && /login\.html/.test(response.url))) {
      window.location.assign('/login.html');
      return true;
    }
    return false;
  }

  async function readJson(response) {
    const contentType = response.headers.get('content-type') || '';
    if (!contentType.includes('application/json')) return {};
    return response.json();
  }

  async function loadStatus() {
    try {
      const response = await fetch('/activities/ask-track/status', { credentials: 'same-origin' });
      if (redirectToLogin(response)) return;
      if (!response.ok) throw new Error('Could not check AI provider settings.');
      const result = await readJson(response);
      configured = result.configured === true;
      if (configured) {
        connectionState.classList.add('ready');
        connectionLabel.textContent = 'Ready to explore';
      } else {
        connectionState.classList.add('unavailable');
        connectionLabel.textContent = 'Assistant not configured';
        errorMessage.textContent = 'Set AI_API_KEY and AI_MODEL in the app environment to enable track chat.';
        errorMessage.hidden = false;
      }
    } catch (error) {
      connectionState.classList.add('unavailable');
      connectionLabel.textContent = 'Could not connect';
      errorMessage.textContent = error.message || 'Could not check the assistant settings.';
      errorMessage.hidden = false;
    }
    input.disabled = !configured;
    sendButton.disabled = !configured || busy || !input.value.trim();
    suggestionButtons.forEach(button => { button.disabled = !configured; });
  }

  function renderMessage(role, content) {
    welcome.hidden = true;
    const row = document.createElement('div');
    row.className = `message ${role}`;

    const avatar = document.createElement('span');
    avatar.className = 'avatar';
    avatar.setAttribute('aria-hidden', 'true');
    avatar.textContent = role === 'user' ? 'YOU' : 'FE';

    const text = document.createElement('div');
    text.className = 'message-content';
    text.textContent = content;
    row.append(avatar, text);
    conversation.appendChild(row);
    conversation.scrollTop = conversation.scrollHeight;
  }

  function setBusy(value) {
    busy = value;
    loading.hidden = !value;
    form.setAttribute('aria-busy', String(value));
    sendButton.disabled = value || !configured || !input.value.trim();
    suggestionButtons.forEach(button => { button.disabled = value || !configured; });
  }

  async function submitQuestion() {
    const question = input.value.trim();
    if (!question || busy || !configured) return;
    errorMessage.hidden = true;
    errorMessage.textContent = '';
    messages.push({ role: 'user', content: question });
    renderMessage('user', question);
    input.value = '';
    input.style.height = 'auto';
    setBusy(true);

    try {
      const response = await fetch('/activities/ask-track/chat', {
        method: 'POST',
        credentials: 'same-origin',
        headers: { 'Content-Type': 'application/json', 'Accept': 'application/json' },
        body: JSON.stringify({ messages: messages.slice(-12) })
      });
      if (redirectToLogin(response)) return;
      const payload = await readJson(response);
      if (!response.ok) throw new Error(payload.message || 'The assistant could not answer. Please try again.');
      if (typeof payload.answer !== 'string' || !payload.answer.trim()) {
        throw new Error('The assistant returned an empty answer. Please try again.');
      }
      messages.push({ role: 'assistant', content: payload.answer });
      renderMessage('assistant', payload.answer);
    } catch (error) {
      messages.pop();
      errorMessage.textContent = error.message || 'Something went wrong while asking about your tracks.';
      errorMessage.hidden = false;
    } finally {
      setBusy(false);
      input.focus();
    }
  }

  form.addEventListener('submit', event => {
    event.preventDefault();
    submitQuestion();
  });

  input.addEventListener('input', () => {
    input.style.height = 'auto';
    input.style.height = `${Math.min(input.scrollHeight, 150)}px`;
    sendButton.disabled = !configured || busy || !input.value.trim();
  });

  input.addEventListener('keydown', event => {
    if (event.key === 'Enter' && !event.shiftKey) {
      event.preventDefault();
      if (!sendButton.disabled) submitQuestion();
    }
  });

  suggestionButtons.forEach(button => {
    button.addEventListener('click', () => {
      input.value = button.dataset.prompt || '';
      input.dispatchEvent(new Event('input', { bubbles: true }));
      if (configured && !busy) submitQuestion();
      else input.focus();
    });
  });

  loadStatus();
})();
