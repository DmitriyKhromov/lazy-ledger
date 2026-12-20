import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import { mockApi, problem, renderApp } from '../test/utils';
import CategoriesPage from './CategoriesPage';

const categories = [
  { id: 'c1', name: 'Зарплата', type: 'INCOME' },
  { id: 'c2', name: 'Еда', type: 'EXPENSE' },
];

describe('UI-003: категории', () => {
  it('показывает категории по типам', async () => {
    mockApi({ 'GET /api/accounts': { body: [] }, 'GET /api/categories': { body: categories } });
    renderApp(<CategoriesPage />);

    const income = await screen.findByRole('list', { name: 'Доходы' });
    const expense = screen.getByRole('list', { name: 'Расходы' });
    expect(within(income).getByText('Зарплата')).toBeInTheDocument();
    expect(within(expense).getByText('Еда')).toBeInTheDocument();
  });

  it('создаёт категорию с выбранным типом', async () => {
    const api = mockApi({
      'GET /api/accounts': { body: [] },
      'GET /api/categories': { body: categories },
      'POST /api/categories': { status: 201, body: { id: 'c3', name: 'Подарки', type: 'INCOME' } },
    });
    renderApp(<CategoriesPage />);

    await userEvent.click(await screen.findByRole('button', { name: 'Создать категорию' }));
    await userEvent.type(screen.getByLabelText('Название'), 'Подарки');
    await userEvent.click(screen.getByRole('combobox', { name: 'Тип' }));
    await userEvent.click(await screen.findByRole('option', { name: 'Доход' }));
    await userEvent.click(screen.getByRole('button', { name: 'Сохранить' }));

    await screen.findByText('Категория создана');
    expect(api.find('POST', '/api/categories')[0].body).toEqual({ name: 'Подарки', type: 'INCOME' });
  });

  it('конфликт имени показывается у поля', async () => {
    mockApi({
      'GET /api/accounts': { body: [] },
      'GET /api/categories': { body: categories },
      'POST /api/categories': problem(409, 'CATEGORY_NAME_TAKEN', 'Категория с таким названием уже существует'),
    });
    renderApp(<CategoriesPage />);

    await userEvent.click(await screen.findByRole('button', { name: 'Создать категорию' }));
    await userEvent.type(screen.getByLabelText('Название'), 'еда');
    await userEvent.click(screen.getByRole('button', { name: 'Сохранить' }));

    expect(await screen.findByText('Категория с таким названием уже существует')).toBeInTheDocument();
  });

  it('удаление категории требует подтверждения', async () => {
    const api = mockApi({
      'GET /api/accounts': { body: [] },
      'GET /api/categories': { body: categories },
      'DELETE /api/categories/c2': { status: 204 },
    });
    renderApp(<CategoriesPage />);

    await userEvent.click(await screen.findByRole('button', { name: 'Удалить Еда' }));
    const dialog = await screen.findByRole('dialog');
    expect(api.find('DELETE', '/api/categories/c2')).toHaveLength(0);
    await userEvent.click(within(dialog).getByRole('button', { name: 'Удалить' }));

    await screen.findByText('Категория удалена');
    expect(api.find('DELETE', '/api/categories/c2')).toHaveLength(1);
  });

  it('выбран общий счёт без категорий: личные категории не показаны', async () => {
    const shared = {
      id: 's1',
      name: 'Семья',
      kind: 'SHARED',
      transactionCount: 0,
      ownerEmails: ['a@example.com'],
      partnerEmail: null,
      unreadChangeCount: 0,
      pendingInvitation: null,
      createdAt: '2026-01-01T00:00:00Z',
    };
    const api = mockApi({
      'GET /api/accounts': { body: [shared] },
      'GET /api/categories': (call) =>
        call.query.get('accountId') === 's1' ? { body: [] } : { body: categories },
    });
    renderApp(<CategoriesPage />);

    expect(await screen.findByText('Еда')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('combobox', { name: 'Контур' }));
    await userEvent.click(await screen.findByRole('option', { name: 'Семья' }));

    expect(await screen.findAllByText('Пока нет категорий')).toHaveLength(2);
    expect(screen.queryByText('Еда')).not.toBeInTheDocument();
    expect(api.find('GET', '/api/categories').some((c) => c.query.get('accountId') === 's1')).toBe(true);
  });

  it('подпись «Контур» поднята, когда выбраны «Личные»', async () => {
    mockApi({ 'GET /api/accounts': { body: [] }, 'GET /api/categories': { body: categories } });
    renderApp(<CategoriesPage />);

    expect(await screen.findByRole('combobox', { name: 'Контур' })).toHaveTextContent('Личные');
    expect(screen.getByText('Контур', { selector: 'label' })).toHaveAttribute('data-shrink', 'true');
  });

  it('создание категории в контуре общего счёта отправляет accountId', async () => {
    const shared = {
      id: 's1',
      name: 'Семья',
      kind: 'SHARED',
      transactionCount: 0,
      ownerEmails: ['a@example.com'],
      partnerEmail: null,
      unreadChangeCount: 0,
      pendingInvitation: null,
      createdAt: '2026-01-01T00:00:00Z',
    };
    const api = mockApi({
      'GET /api/accounts': { body: [shared] },
      'GET /api/categories': { body: [] },
      'POST /api/categories': { status: 201, body: { id: 'c3', name: 'Дом', type: 'EXPENSE', accountId: 's1' } },
    });
    renderApp(<CategoriesPage />);

    await userEvent.click(await screen.findByRole('combobox', { name: 'Контур' }));
    await userEvent.click(await screen.findByRole('option', { name: 'Семья' }));
    await userEvent.click(await screen.findByRole('button', { name: 'Создать категорию' }));
    await userEvent.type(screen.getByLabelText('Название'), 'Дом');
    await userEvent.click(screen.getByRole('button', { name: 'Сохранить' }));

    await screen.findByText('Категория создана');
    expect(api.find('POST', '/api/categories')[0].body).toEqual({ name: 'Дом', type: 'EXPENSE', accountId: 's1' });
  });

  it('два общих счёта: переключение контура не смешивает категории', async () => {
    const family = {
      id: 's1',
      name: 'Семья',
      kind: 'SHARED',
      transactionCount: 0,
      ownerEmails: ['a@example.com'],
      partnerEmail: null,
      unreadChangeCount: 0,
      pendingInvitation: null,
      createdAt: '2026-01-01T00:00:00Z',
    };
    const dacha = { ...family, id: 's2', name: 'Дача' };
    const api = mockApi({
      'GET /api/accounts': { body: [family, dacha] },
      'GET /api/categories': (call) => {
        const accountId = call.query.get('accountId');
        if (accountId === 's1') return { body: [{ id: 'c3', name: 'Продукты', type: 'EXPENSE' }] };
        if (accountId === 's2') return { body: [{ id: 'c4', name: 'Ремонт', type: 'EXPENSE' }] };
        return { body: categories };
      },
    });
    renderApp(<CategoriesPage />);

    expect(await screen.findByText('Еда')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('combobox', { name: 'Контур' }));
    await userEvent.click(await screen.findByRole('option', { name: 'Семья' }));
    expect(await screen.findByText('Продукты')).toBeInTheDocument();
    expect(screen.queryByText('Еда')).not.toBeInTheDocument();

    await userEvent.click(screen.getByRole('combobox', { name: 'Контур' }));
    await userEvent.click(await screen.findByRole('option', { name: 'Дача' }));
    expect(await screen.findByText('Ремонт')).toBeInTheDocument();
    expect(screen.queryByText('Продукты')).not.toBeInTheDocument();

    await userEvent.click(screen.getByRole('combobox', { name: 'Контур' }));
    await userEvent.click(await screen.findByRole('option', { name: 'Личные' }));
    expect(await screen.findByText('Еда')).toBeInTheDocument();
    expect(api.find('GET', '/api/categories').some((c) => c.query.get('accountId') === 's1')).toBe(true);
    expect(api.find('GET', '/api/categories').some((c) => c.query.get('accountId') === 's2')).toBe(true);
  });

  it('вкладка правил общего счёта запрашивает правила с accountId', async () => {
    const shared = {
      id: 's1',
      name: 'Семья',
      kind: 'SHARED',
      transactionCount: 0,
      ownerEmails: ['a@example.com'],
      partnerEmail: null,
      unreadChangeCount: 0,
      pendingInvitation: null,
      createdAt: '2026-01-01T00:00:00Z',
    };
    const api = mockApi({
      'GET /api/accounts': { body: [shared] },
      'GET /api/categories': (call) =>
        call.query.get('accountId') === 's1'
          ? { body: [{ id: 'c3', name: 'Продукты', type: 'EXPENSE' }] }
          : { body: categories },
      'GET /api/rules': (call) =>
        call.query.get('accountId') === 's1'
          ? { body: [{ id: 'r3', pattern: 'лента', categoryId: 'c3', categoryName: 'Продукты', position: 1 }] }
          : { body: [{ id: 'r1', pattern: 'кофе', categoryId: 'c2', categoryName: 'Еда', position: 1 }] },
    });
    renderApp(<CategoriesPage />);

    await userEvent.click(await screen.findByRole('combobox', { name: 'Контур' }));
    await userEvent.click(await screen.findByRole('option', { name: 'Семья' }));
    await userEvent.click(screen.getByRole('tab', { name: 'Правила' }));

    expect(await screen.findByText('лента')).toBeInTheDocument();
    expect(screen.queryByText('кофе')).not.toBeInTheDocument();
    expect(api.find('GET', '/api/rules').some((c) => c.query.get('accountId') === 's1')).toBe(true);
  });
});
