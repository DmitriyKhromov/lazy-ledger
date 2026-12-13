import createClient from 'openapi-fetch';
import type { paths } from './schema';

const TOKEN_KEY = 'accessToken';

export const tokenStorage = {
  get: () => localStorage.getItem(TOKEN_KEY),
  set: (token: string) => localStorage.setItem(TOKEN_KEY, token),
  clear: () => localStorage.removeItem(TOKEN_KEY),
};

/** Типизированный клиент, сгенерированный из specs/api/openapi.yaml (npm run gen:api). */
export const api = createClient<paths>({
  baseUrl: '/api',
  fetch: async (request) => {
    const token = tokenStorage.get();
    if (token) request.headers.set('Authorization', `Bearer ${token}`);
    const response = await fetch(request);
    if (response.status === 401 && token) {
      tokenStorage.clear();
      window.location.assign('/login');
    }
    return response;
  },
});
