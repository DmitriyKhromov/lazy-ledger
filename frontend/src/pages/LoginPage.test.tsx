import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import { Route, Routes } from 'react-router-dom';
import App from '../App';
import { mockApi, problem, renderApp } from '../test/utils';
import LoginPage from './LoginPage';

function LoginRoutes() {
  return (
    <Routes>
      <Route path="/login" element={<LoginPage mode="login" />} />
      <Route path="/register" element={<LoginPage mode="register" />} />
      <Route path="/transactions" element={<div>Страница операций</div>} />
    </Routes>
  );
}

describe('UI-001: вход и регистрация', () => {
  it('неверный пароль: показано сообщение, пользователь остаётся на странице входа', async () => {
    mockApi({ 'POST /api/auth/login': problem(401, 'INVALID_CREDENTIALS', 'Invalid credentials') });
    renderApp(<LoginRoutes />, '/login');

    await userEvent.type(screen.getByLabelText('Email'), 'user@example.com');
    await userEvent.type(screen.getByLabelText('Пароль'), 'wrong-password');
    await userEvent.click(screen.getByRole('button', { name: 'Войти' }));

    expect(await screen.findByText('Неверный email или пароль')).toBeInTheDocument();
    expect(screen.getByTestId('location')).toHaveTextContent('/login');
    expect(localStorage.getItem('accessToken')).toBeNull();
  });

  it('успешный вход: токен сохраняется и происходит переход на «Операции»', async () => {
    const api = mockApi({
      'POST /api/auth/login': { body: { accessToken: 'jwt-token', tokenType: 'Bearer', expiresIn: 43200 } },
      'GET /api/auth/me': { body: { id: 'u1', email: 'user@example.com' } },
    });
    renderApp(<LoginRoutes />, '/login');

    await userEvent.type(screen.getByLabelText('Email'), 'user@example.com');
    await userEvent.type(screen.getByLabelText('Пароль'), 'password1');
    await userEvent.click(screen.getByRole('button', { name: 'Войти' }));

    expect(await screen.findByText('Страница операций')).toBeInTheDocument();
    expect(screen.getByTestId('location')).toHaveTextContent('/transactions');
    expect(localStorage.getItem('accessToken')).toBe('jwt-token');
    expect(api.find('POST', '/api/auth/login')[0].body).toEqual({ email: 'user@example.com', password: 'password1' });
  });

  it('ошибки валидации показываются под полями', async () => {
    mockApi({
      'POST /api/auth/register': problem(400, 'VALIDATION_ERROR', 'Ошибка валидации', {
        errors: [{ field: 'password', message: 'Пароль слишком короткий' }],
      }),
    });
    renderApp(<LoginRoutes />, '/register');

    await userEvent.type(screen.getByLabelText('Email'), 'user@example.com');
    await userEvent.type(screen.getByLabelText('Пароль'), 'short');
    await userEvent.click(screen.getByRole('button', { name: 'Зарегистрироваться' }));

    expect(await screen.findByText('Пароль слишком короткий')).toBeInTheDocument();
  });

  it('email уже занят: общее сообщение', async () => {
    mockApi({ 'POST /api/auth/register': problem(409, 'EMAIL_ALREADY_EXISTS', 'exists') });
    renderApp(<LoginRoutes />, '/register');

    await userEvent.type(screen.getByLabelText('Email'), 'user@example.com');
    await userEvent.type(screen.getByLabelText('Пароль'), 'password1');
    await userEvent.click(screen.getByRole('button', { name: 'Зарегистрироваться' }));

    expect(await screen.findByText(/уже зарегистрирован/)).toBeInTheDocument();
  });

  it('успешная регистрация выполняет вход', async () => {
    const api = mockApi({
      'POST /api/auth/register': { status: 201, body: { id: 'u1', email: 'new@example.com' } },
      'POST /api/auth/login': { body: { accessToken: 'jwt', tokenType: 'Bearer', expiresIn: 1 } },
      'GET /api/auth/me': { body: { id: 'u1', email: 'new@example.com' } },
    });
    renderApp(<LoginRoutes />, '/register');

    await userEvent.type(screen.getByLabelText('Email'), 'new@example.com');
    await userEvent.type(screen.getByLabelText('Пароль'), 'password1');
    await userEvent.click(screen.getByRole('button', { name: 'Зарегистрироваться' }));

    expect(await screen.findByText('Страница операций')).toBeInTheDocument();
    expect(api.find('POST', '/api/auth/login')).toHaveLength(1);
  });

  it('нет токена: внутренний URL ведёт на страницу входа', async () => {
    mockApi({});
    renderApp(<App />, '/accounts');

    await waitFor(() => expect(screen.getByTestId('location')).toHaveTextContent('/login'));
    expect(screen.getByRole('heading', { name: 'Вход' })).toBeInTheDocument();
  });

  it('ответ 401 разлогинивает пользователя и ведёт на страницу входа', async () => {
    localStorage.setItem('accessToken', 'expired');
    mockApi({
      'GET /api/auth/me': { body: { id: 'u1', email: 'user@example.com' } },
      'GET /api/accounts': problem(401, 'UNAUTHORIZED', 'expired'),
    });
    renderApp(<App />, '/accounts');

    await waitFor(() => expect(screen.getByTestId('location')).toHaveTextContent('/login'));
    expect(localStorage.getItem('accessToken')).toBeNull();
  });
});
