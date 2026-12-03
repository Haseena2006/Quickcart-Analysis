/** @vitest-environment jsdom */
import { act, createElement } from 'react';
import { createRoot } from 'react-dom/client';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

vi.mock('./api', () => ({
  default: {
    get: vi.fn(),
    post: vi.fn(),
    put: vi.fn(),
    delete: vi.fn()
  },
  connectLiveEvents: vi.fn(() => Promise.resolve())
}));

import api from './api';
import App from './App';

const demoCustomers = [{ id: 11, name: 'Demo Buyer', orders: 1, spent: 12, demoData: true }];
const realCustomers = [{ id: 22, name: 'Real Buyer', orders: 1, spent: 25, demoData: false }];

function deferred() {
  let resolve;
  let reject;
  const promise = new Promise((resolvePromise, rejectPromise) => {
    resolve = resolvePromise;
    reject = rejectPromise;
  });
  return { promise, resolve, reject };
}

function findButton(text) {
  return Array.from(document.querySelectorAll('button'))
    .find(button => button.textContent.trim() === text);
}

async function settle() {
  await act(async () => {
    await new Promise(resolve => window.setTimeout(resolve, 0));
  });
}

describe('customer data mode switching', () => {
  let container;
  let root;

  beforeEach(() => {
    globalThis.IS_REACT_ACT_ENVIRONMENT = true;
    localStorage.setItem('qc_token', 'test-token');
    container = document.createElement('div');
    document.body.appendChild(container);
  });

  afterEach(async () => {
    if (root) {
      await act(async () => root.unmount());
      root = null;
    }
    container.remove();
    localStorage.clear();
    vi.clearAllMocks();
  });

  async function renderApp(realCustomerRequest) {
    api.get.mockImplementation((path, options = {}) => {
      if (path === '/auth/me') {
        return Promise.resolve({ data: { name: 'Store owner', email: 'owner@example.com' } });
      }
      if (path === '/dashboard/overview') {
        return Promise.resolve({ data: { totalOrders: 0, totalRevenue: 0, hasDemoData: true } });
      }
      if (path === '/orders' || path === '/products' || path === '/categories') {
        return Promise.resolve({ data: [] });
      }
      if (path === '/customer-profiles') {
        return options.params?.demo ? Promise.resolve({ data: demoCustomers }) : realCustomerRequest;
      }
      throw new Error(`Unexpected API request: ${path}`);
    });

    root = createRoot(container);
    await act(async () => root.render(createElement(App)));
    await settle();
  }

  async function openCustomersAndSwitchToReal() {
    await act(async () => findButton('Customers').click());
    await act(async () => findButton('View real data').click());
    await settle();
  }

  it('hides demo customers while real profiles are pending, then shows only real profiles', async () => {
    const realRequest = deferred();
    await renderApp(realRequest.promise);
    await act(async () => findButton('Customers').click());
    expect(container.textContent).toContain('Demo Buyer');

    await act(async () => findButton('View real data').click());
    await settle();

    expect(container.textContent).not.toContain('Demo Buyer');
    expect(container.textContent).toContain('Loading customers');
    expect(api.get).toHaveBeenCalledWith('/customer-profiles', { params: { demo: false } });

    await act(async () => {
      realRequest.resolve({ data: realCustomers });
      await realRequest.promise;
    });
    await settle();

    expect(container.textContent).toContain('Real Buyer');
    expect(container.textContent).not.toContain('Demo Buyer');
  });

  it('shows an error instead of demo customers when the real profile request fails', async () => {
    const realRequest = deferred();
    await renderApp(realRequest.promise);
    await openCustomersAndSwitchToReal();

    await act(async () => {
      realRequest.reject(new Error('request failed'));
      await realRequest.promise.catch(() => {});
    });
    await settle();

    expect(container.textContent).not.toContain('Demo Buyer');
    expect(container.querySelector('[role="alert"]')?.textContent)
      .toContain('Could not load customers');
  });
});
