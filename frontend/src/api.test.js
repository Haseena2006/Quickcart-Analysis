import { describe, expect, it } from 'vitest';
import api from './api';

describe('API client', () => {
  it('uses relative API paths for Render deployment', () => {
    expect(api.defaults.baseURL).toBe('/api');
  });
});
