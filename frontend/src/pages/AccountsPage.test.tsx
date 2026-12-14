import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import { mockApi, problem, renderApp } from '../test/utils';
import AccountsPage from './AccountsPage';

const accounts = [
  { id: 'a1', name: 'Карта', transactionCount: 12, createdAt: '2026-01-01T00:00:00Z' },
  { id: 'a2', name: 'Наличные', transactionCount: 0, createdAt: '2026-01-02T00:00:00Z' },
];

describe('UI-002: счета', () => {
  it('показывает таблицу счетов с числом операций', async () => {
    mockApi({ 'GET /api/accounts': { body: accounts } });
    renderApp(<AccountsPage />);

    const row = (await screen.findByText('Карта')).closest('tr')!;
    expect(within(row).getByText('12')).toBeInTheDocument();
    expect(screen.getByText('Наличные')).toBeInTheDocument();
  });

  it('создаёт счёт и перезагружает список', async () => {
    const api = mockApi({
      'GET /api/accounts': { body: accounts },
      'POST /api/accounts': { status: 201, body: { ...accounts[0], id: 'a3', name: 'Депозит' } },
    });
    renderApp(<AccountsPage />);

    await userEvent.click(await screen.findByRole('button', { name: 'Создать счёт' }));
    await userEvent.type(screen.getByLabelText('Название'), 'Депозит');
    await userEvent.click(screen.getByRole('button', { name: 'Сохранить' }));

    await screen.findByText('Счёт создан');
    expect(api.find('POST', '/api/accounts')[0].body).toEqual({ name: 'Депозит' });
    expect(api.find('GET', '/api/accounts').length).toBeGreaterThanOrEqual(2);
  });

  it('дубликат имени: ошибка ACCOUNT_NAME_TAKEN показана у поля', async () => {
    mockApi({
      'GET /api/accounts': { body: accounts },
      'POST /api/accounts': problem(409, 'ACCOUNT_NAME_TAKEN', 'Счёт с таким названием уже существует'),
    });
    renderApp(<AccountsPage />);

    await userEvent.click(await screen.findByRole('button', { name: 'Создать счёт' }));
    await userEvent.type(screen.getByLabelText('Название'), 'карта');
    await userEvent.click(screen.getByRole('button', { name: 'Сохранить' }));

    const message = await screen.findByText('Счёт с таким названием уже существует');
    const field = screen.getByLabelText('Название');
    expect(field).toHaveAttribute('aria-invalid', 'true');
    expect(message.id).toBe(field.getAttribute('aria-describedby'));
  });

  it('переименование отправляет PATCH', async () => {
    const api = mockApi({
      'GET /api/accounts': { body: accounts },
      'PATCH /api/accounts/a1': { body: { ...accounts[0], name: 'Основная' } },
    });
    renderApp(<AccountsPage />);

    await userEvent.click(await screen.findByRole('button', { name: 'Переименовать Карта' }));
    const input = screen.getByLabelText('Название');
    await userEvent.clear(input);
    await userEvent.type(input, 'Основная');
    await userEvent.click(screen.getByRole('button', { name: 'Сохранить' }));

    await screen.findByText('Счёт переименован');
    expect(api.find('PATCH', '/api/accounts/a1')[0].body).toEqual({ name: 'Основная' });
  });

  it('удаление требует подтверждения с предупреждением об операциях', async () => {
    const api = mockApi({
      'GET /api/accounts': { body: accounts },
      'DELETE /api/accounts/a1': { status: 204 },
    });
    renderApp(<AccountsPage />);

    await userEvent.click(await screen.findByRole('button', { name: 'Удалить Карта' }));
    const dialog = await screen.findByRole('dialog');
    expect(dialog).toHaveTextContent('будут удалены все его операции');
    expect(api.find('DELETE', '/api/accounts/a1')).toHaveLength(0);

    await userEvent.click(within(dialog).getByRole('button', { name: 'Удалить' }));
    await screen.findByText('Счёт удалён');
    expect(api.find('DELETE', '/api/accounts/a1')).toHaveLength(1);
  });

  it('ошибка загрузки показывается с кнопкой повтора', async () => {
    mockApi({ 'GET /api/accounts': problem(500, 'INTERNAL_ERROR', 'Что-то пошло не так') });
    renderApp(<AccountsPage />);

    expect(await screen.findByText('Что-то пошло не так')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Повторить' })).toBeInTheDocument();
  });
});
