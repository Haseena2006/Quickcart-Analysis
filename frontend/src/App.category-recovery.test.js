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

function findButton(text) {
  return Array.from(document.querySelectorAll('button'))
    .find(button => button.textContent.trim() === text);
}

async function settle() {
  await act(async () => {
    await new Promise(resolve => window.setTimeout(resolve, 0));
  });
}

describe('category recovery', () => {
  let container;
  let root;
  let categoryRows;
  let failCategoryFetch;

  beforeEach(() => {
    globalThis.IS_REACT_ACT_ENVIRONMENT = true;
    localStorage.setItem('qc_token', 'test-token');
    categoryRows = [];
    failCategoryFetch = false;
    container = document.createElement('div');
    document.body.appendChild(container);
    api.get.mockImplementation(path => {
      if (path === '/auth/me') {
        return Promise.resolve({ data: { name: 'Store owner', email: 'owner@example.com', role: 'USER' } });
      }
      if (path === '/dashboard/overview') {
        return Promise.resolve({ data: {
          totalOrders: 0, totalRevenue: 0, totalCustomerProfiles: 0,
          uniqueBuyers: 0, totalCategories: categoryRows.length,
          totalProducts: 0, hasDemoData: false
        } });
      }
      if (path === '/categories') {
        return failCategoryFetch
          ? Promise.reject(new Error('category refresh failed'))
          : Promise.resolve({ data: categoryRows });
      }
      if (['/orders', '/products', '/customer-profiles'].includes(path)) {
        return Promise.resolve({ data: [] });
      }
      throw new Error(`Unexpected API request: ${path}`);
    });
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

  async function openCategories() {
    root = createRoot(container);
    await act(async () => root.render(createElement(App)));
    await settle();
    await act(async () => findButton('Categories').click());
  }

  it('recovers account-derived categories without requiring admin access', async () => {
    await openCategories();
    api.post.mockImplementation(async (path, body) => {
      expect(path).toBe('/categories/recover');
      expect(body).toEqual({ useStarterCategories: false });
      categoryRows = [
        { id: 1, name: 'Electronics', productCount: 1, orderCount: 0 },
        { id: 2, name: 'Home & Living', productCount: 0, orderCount: 1 }
      ];
      return { data: {
        recoveredCount: 2, categoryCount: 2,
        starterCategoriesAvailable: false, starterCategoriesAdded: false
      } };
    });

    await act(async () => findButton('Recover from existing records').click());
    await settle();

    expect(container.textContent).toContain('Electronics');
    expect(container.textContent).toContain('Home & Living');
    expect(api.post).toHaveBeenCalledTimes(1);
  });

  it('offers starter categories only after recovery finds no source categories', async () => {
    await openCategories();
    api.post.mockImplementation(async (_path, body) => {
      if (!body.useStarterCategories) {
        return { data: {
          recoveredCount: 0, categoryCount: 0,
          starterCategoriesAvailable: true, starterCategoriesAdded: false
        } };
      }
      categoryRows = [{ id: 1, name: 'Electronics', productCount: 0, orderCount: 0 }];
      return { data: {
        recoveredCount: 7, categoryCount: 7,
        starterCategoriesAvailable: false, starterCategoriesAdded: true
      } };
    });

    await act(async () => findButton('Recover from existing records').click());
    await settle();
    expect(findButton('Add starter categories')).toBeTruthy();

    await act(async () => findButton('Add starter categories').click());
    await settle();

    expect(api.post).toHaveBeenLastCalledWith('/categories/recover', { useStarterCategories: true });
    expect(container.textContent).toContain('Electronics');
  });

  it('reports when recovered categories could not be reloaded', async () => {
    await openCategories();
    failCategoryFetch = true;
    api.post.mockResolvedValue({ data: {
      recoveredCount: 1, categoryCount: 1,
      starterCategoriesAvailable: false, starterCategoriesAdded: false
    } });

    await act(async () => findButton('Recover from existing records').click());
    await settle();

    expect(container.textContent)
      .toContain('Categories were recovered, but the list could not be refreshed');
    expect(container.textContent).not.toContain('1 categories recovered');
  });
});
