
import axios from 'axios';

const api = axios.create({
  baseURL: import.meta.env.VITE_API_URL || '/api',
  timeout: 10000
});

api.interceptors.request.use(config => {
  const token = localStorage.getItem('qc_token');
  if (token) config.headers.Authorization = `Bearer ${token}`;
  return config;
});

api.interceptors.response.use(
  response => response,
  error => {
    const authRequest = /\/auth\/(login|register)$/.test(error.config?.url || '');

    if (error.response?.status === 401 && !authRequest) {
      window.dispatchEvent(new Event('qc:unauthorized'));
    }

    return Promise.reject(error);
  }
);

export async function connectLiveEvents({ signal, onConnected, onOrderCreated }) {
  const token = localStorage.getItem('qc_token');

  const response = await fetch(`${api.defaults.baseURL}/live/events`, {
    headers: token ? { Authorization: `Bearer ${token}` } : {},
    signal
  });

  if (response.status === 401) {
    window.dispatchEvent(new Event('qc:unauthorized'));
    return;
  }

  if (!response.ok || !response.body) {
    throw new Error('Live connection failed');
  }

  onConnected();

  const reader = response.body.getReader();
  const decoder = new TextDecoder();
  let buffer = '';

  while (true) {
    const { done, value } = await reader.read();

    if (done) return;

    buffer += decoder.decode(value, { stream: true });

    const events = buffer.split(/\r?\n\r?\n/);
    buffer = events.pop() || '';

    for (const event of events) {
      if (event.split(/\r?\n/).some(line => line === 'event: order-created')) {
        onOrderCreated();
      }
    }
  }
}

export default api;

