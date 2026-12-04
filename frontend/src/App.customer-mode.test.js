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

const demoCustomers = [{ id: 11, name: 'Demo Buyer', orders: 1, spent: 12, provenance: 'DEMO' }];
const realCustomers = [{ id: 22, name: 'Real Buyer', orders: 1, spent: 25, provenance: 'REAL' }];
const unknownCustomers = [{
  id: 33, name: 'Legacy Buyer', provenance: 'UNKNOWN', realOrders: 0, demoOrders: 1
}];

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

  async function renderApp(demoCustomerRequest, hasDemoData = true) {
    api.get.mockImplementation((path, options = {}) => {
      if (path === '/auth/me') {
        return Promise.resolve({ data: { name: 'Store owner', email: 'owner@example.com', role: 'USER' } });
      }
      if (path === '/dashboard/overview') {
        return Promise.resolve({ data: {
          totalOrders: 0, totalRevenue: 0, totalCustomerProfiles: 1,
          uniqueBuyers: 1, totalCategories: 2, totalProducts: 7, hasDemoData
        } });
      }
      if (path === '/orders' || path === '/products' || path === '/categories') {
        return Promise.resolve({ data: [] });
      }
      if (path === '/customer-profiles') {
        if (options.params?.provenance === 'UNKNOWN') {
          return Promise.resolve({ data: unknownCustomers });
        }
        return options.params?.demo
          ? demoCustomerRequest
          : Promise.resolve({ data: realCustomers });
      }
      throw new Error(`Unexpected API request: ${path}`);
    });

    root = createRoot(container);
    await act(async () => root.render(createElement(App)));
    await settle();
  }

  async function openCustomersAndSwitchToDemo() {
    await act(async () => findButton('Customers').click());
    await act(async () => findButton('Demo Data').click());
    await settle();
  }

  it('starts in Real Data mode and hides real customers while demo profiles are pending', async () => {
    const demoRequest = deferred();
    await renderApp(demoRequest.promise);
    await act(async () => findButton('Customers').click());
    expect(container.textContent).toContain('Real Buyer');

    await act(async () => findButton('Demo Data').click());
    await settle();

    expect(container.textContent).not.toContain('Real Buyer');
    expect(container.textContent).toContain('Loading customers');
    expect(api.get).toHaveBeenCalledWith('/customer-profiles', { params: { demo: true } });

    await act(async () => {
      demoRequest.resolve({ data: demoCustomers });
      await demoRequest.promise;
    });
    await settle();

    expect(container.textContent).toContain('Demo Buyer');
    expect(container.textContent).not.toContain('Real Buyer');
  });

  it('shows an error instead of real customers when the demo profile request fails', async () => {
    const demoRequest = deferred();
    await renderApp(demoRequest.promise);
    await openCustomersAndSwitchToDemo();

    await act(async () => {
      demoRequest.reject(new Error('request failed'));
      await demoRequest.promise.catch(() => {});
    });
    await settle();

    expect(container.textContent).not.toContain('Real Buyer');
    expect(container.querySelector('[role="alert"]')?.textContent)
      .toContain('Could not load customers');
  });

  it('keeps the mode selector available when no demo data exists', async () => {
    await renderApp(Promise.resolve({ data: [] }), false);

    expect(findButton('Real Data')).toBeTruthy();
    expect(findButton('Demo Data')).toBeTruthy();
    expect(findButton('Real Data').getAttribute('aria-pressed')).toBe('true');
    expect(api.get).toHaveBeenCalledWith('/customer-profiles', { params: { demo: false } });
  });

  it('shows unknown profiles only in a separate review section, never the real customer table', async () => {
    await renderApp(Promise.resolve({ data: demoCustomers }));
    await act(async () => findButton('Customers').click());

    const review = container.querySelector('.customer-provenance-review');
    expect(review?.textContent).toContain('Legacy Buyer');
    expect(container.querySelector('.panel.full-panel > .table-scroll')?.textContent)
      .not.toContain('Legacy Buyer');

    await act(async () => findButton('Demo Data').click());
    await settle();
    expect(container.querySelector('.customer-provenance-review')).toBeNull();
    expect(container.textContent).not.toContain('Legacy Buyer');
  });

  it('requires explicit confirmation before promoting an unknown profile to real', async () => {
    await renderApp(Promise.resolve({ data: demoCustomers }));
    vi.spyOn(window, 'confirm').mockReturnValue(true);
    api.post.mockResolvedValue({ data: {} });
    await act(async () => findButton('Customers').click());
    await act(async () => findButton('Confirm as real').click());
    await settle();

    expect(api.post).toHaveBeenCalledWith('/customer-profiles/33/confirm-real');
  });
});
