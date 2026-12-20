import { ThemeProvider, createTheme } from '@mui/material';
import { render } from '@testing-library/react';
import type { ReactElement } from 'react';
import { MemoryRouter, useLocation } from 'react-router-dom';
import { vi } from 'vitest';
import { AuthProvider } from '../auth/AuthContext';
import { NotifyProvider } from '../components/Notify';
import { MonthContourProvider } from '../monthContour';

export interface RecordedCall {
  method: string;
  path: string;
  query: URLSearchParams;
  body: unknown;
}

export interface MockReply {
  status?: number;
  body?: unknown;
}

type Handler = MockReply | ((call: RecordedCall) => MockReply | Promise<MockReply>);

/** Ответ-ошибка в формате RFC 7807, как у бэкенда. */
export function problem(status: number, code: string, detail: string, extra: Record<string, unknown> = {}): MockReply {
  return { status, body: { type: 'about:blank', title: 'Error', status, code, detail, ...extra } };
}

/**
 * Подменяет глобальный fetch: маршруты вида `'GET /api/accounts'` возвращают JSON.
 * Возвращает список зарегистрированных вызовов для проверок.
 */
export function mockApi(routes: Record<string, Handler>) {
  const calls: RecordedCall[] = [];
  const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const request = input instanceof Request ? input : null;
    const url = new URL(request ? request.url : String(input), window.location.origin);
    const method = (request?.method ?? init?.method ?? 'GET').toUpperCase();
    let body: unknown;
    if (request) {
      const text = await request.clone().text();
      body = text ? JSON.parse(text) : undefined;
    } else if (init?.body instanceof FormData) {
      body = Object.fromEntries(init.body.entries());
    } else if (typeof init?.body === 'string') {
      body = JSON.parse(init.body);
    }
    const call: RecordedCall = { method, path: url.pathname, query: url.searchParams, body };
    calls.push(call);
    const handler = routes[`${method} ${url.pathname}`];
    if (handler === undefined) {
      return new Response(JSON.stringify({ code: 'NOT_MOCKED', detail: `${method} ${url.pathname}` }), { status: 500 });
    }
    const reply = typeof handler === 'function' ? await handler(call) : handler;
    const status = reply.status ?? 200;
    const hasBody = reply.body !== undefined && status !== 204;
    return new Response(hasBody ? JSON.stringify(reply.body) : null, {
      status,
      headers: hasBody ? { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json' } : {},
    });
  });
  vi.stubGlobal('fetch', fetchMock);
  return {
    calls,
    find: (method: string, path: string) => calls.filter((c) => c.method === method && c.path === path),
  };
}

function LocationProbe() {
  const location = useLocation();
  return <div data-testid="location">{location.pathname + location.search}</div>;
}

/** Рендер со всеми провайдерами приложения и маршрутизацией в памяти. */
export function renderApp(ui: ReactElement, route = '/') {
  return render(
    <ThemeProvider theme={createTheme()}>
      <MemoryRouter initialEntries={[route]} future={{ v7_startTransition: true, v7_relativeSplatPath: true }}>
        <NotifyProvider>
          <AuthProvider>
            <MonthContourProvider>
              {ui}
              <LocationProbe />
            </MonthContourProvider>
          </AuthProvider>
        </NotifyProvider>
      </MemoryRouter>
    </ThemeProvider>,
  );
}

export function tx(overrides: Partial<Record<string, unknown>> = {}) {
  return {
    id: 't1',
    accountId: 'a1',
    accountName: 'Карта',
    importId: 'i1',
    bookedOn: '2026-09-10',
    amount: '-180.00',
    description: 'Кофе',
    categoryId: null,
    categoryName: null,
    transferId: null,
    ...overrides,
  };
}

/** Страница ответа `GET /transactions`. */
export function txPage(content: unknown[], extra: Record<string, unknown> = {}) {
  return {
    content,
    page: 0,
    size: 50,
    totalElements: content.length,
    totalPages: 1,
    ...extra,
  };
}

/** Нормализует пробелы (неразрывные и узкие) и минус для сравнения денежных строк. */
export function norm(text: string | null): string {
  return (text ?? '').replace(/[\u00a0\u202f]/g, ' ').replace(/\u2212/g, '-');
}
