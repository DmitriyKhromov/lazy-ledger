import createClient from 'openapi-fetch';
import type { components, paths } from './schema';

const TOKEN_KEY = 'accessToken';

export const tokenStorage = {
  get: () => localStorage.getItem(TOKEN_KEY),
  set: (token: string) => localStorage.setItem(TOKEN_KEY, token),
  clear: () => localStorage.removeItem(TOKEN_KEY),
};

export type Schemas = components['schemas'];

let unauthorizedHandler: (() => void) | null = null;

/** Регистрирует обработчик ответа 401 (разлогинивание и переход на страницу входа). */
export function setUnauthorizedHandler(handler: (() => void) | null) {
  unauthorizedHandler = handler;
}

function handleUnauthorized(response: Response, hadToken: boolean) {
  if (response.status === 401 && hadToken) {
    tokenStorage.clear();
    unauthorizedHandler?.();
  }
}

async function authorizedFetch(request: Request): Promise<Response> {
  const token = tokenStorage.get();
  if (token) request.headers.set('Authorization', `Bearer ${token}`);
  const response = await fetch(request);
  handleUnauthorized(response, token !== null);
  return response;
}

/** Типизированный клиент, сгенерированный из specs/api/openapi.yaml (npm run gen:api). */
export const api = createClient<paths>({
  baseUrl: `${window.location.origin}/api`,
  fetch: authorizedFetch,
});

/** Загрузка выписки: multipart/form-data с полями accountId и file. */
export async function uploadImport(accountId: string, file: File) {
  const form = new FormData();
  form.append('accountId', accountId);
  form.append('file', file);
  const token = tokenStorage.get();
  const response = await fetch(`${window.location.origin}/api/imports`, {
    method: 'POST',
    body: form,
    headers: token ? { Authorization: `Bearer ${token}` } : {},
  });
  handleUnauthorized(response, token !== null);
  const text = await response.text();
  const body = text ? (JSON.parse(text) as unknown) : undefined;
  return response.ok
    ? { data: body as Schemas['Import'], error: undefined, response }
    : { data: undefined, error: body as Schemas['ImportProblem'], response };
}
