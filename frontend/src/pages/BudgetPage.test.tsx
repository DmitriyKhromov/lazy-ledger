import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mockApi, norm, renderApp } from '../test/utils';
import BudgetPage from './BudgetPage';

const categories = [
  { id: 'c2', name: 'Еда', type: 'EXPENSE' },
  { id: 'c3', name: 'Транспорт', type: 'EXPENSE' },
  { id: 'c4', name: 'Развлечения', type: 'EXPENSE' },
];

const budget = {
  month: '2026-09',
  items: [
    {
      categoryId: 'c2',
      categoryName: 'Еда',
      amount: '10000.00',
      spent: '5500.00',
      remaining: '4500.00',
      usedPercent: '55.00',
      overBudget: false,
    },
    {
      categoryId: 'c3',
      categoryName: 'Транспорт',
      amount: '400.00',
      spent: '500.00',
      remaining: '-100.00',
      usedPercent: '125.00',
      overBudget: true,
    },
  ],
  totals: { budget: '10400.00', spent: '6000.00', remaining: '4400.00' },
};

describe('UI-006: бюджет', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-09-15T12:00:00'));
  });
  afterEach(() => vi.useRealTimers());

  it('по умолчанию текущий месяц; строки, итоги и выделение перерасхода', async () => {
    const api = mockApi({
      'GET /api/budgets/2026-09': { body: budget },
      'GET /api/accounts': { body: [] },
      'GET /api/categories': { body: categories },
    });
    renderApp(<BudgetPage />);

    const food = (await screen.findByText('Еда', { selector: 'td' })).closest('tr')!;
    expect(api.find('GET', '/api/budgets/2026-09')).toHaveLength(1);
    expect(food).toHaveAttribute('data-over-budget', 'false');
    expect(norm(food.textContent)).toContain('5 500,00 ₽');
    expect(norm(food.textContent)).toContain('4 500,00 ₽');

    const transport = screen.getByText('Транспорт', { selector: 'td' }).closest('tr')!;
    expect(transport).toHaveAttribute('data-over-budget', 'true');
    expect(norm(transport.textContent)).toContain('-100,00 ₽');

    const total = screen.getByText('Итого').closest('tr')!;
    expect(norm(total.textContent)).toContain('10 400,00 ₽');
    expect(norm(total.textContent)).toContain('6 000,00 ₽');
    expect(norm(total.textContent)).toContain('4 400,00 ₽');
  });

  it('переключение месяца стрелками загружает бюджет другого месяца', async () => {
    const api = mockApi({
      'GET /api/budgets/2026-09': { body: budget },
      'GET /api/budgets/2026-10': {
        body: { month: '2026-10', items: [], totals: { budget: '0.00', spent: '0.00', remaining: '0.00' } },
      },
      'GET /api/accounts': { body: [] },
      'GET /api/categories': { body: categories },
    });
    renderApp(<BudgetPage />);
    await screen.findByText('Еда', { selector: 'td' });

    await userEvent.click(screen.getByRole('button', { name: 'Следующий месяц' }));

    expect(await screen.findByText('На этот месяц бюджет не задан')).toBeInTheDocument();
    expect(api.find('GET', '/api/budgets/2026-10')).toHaveLength(1);
  });

  it('редактирование суммы по месту отправляет PUT', async () => {
    const api = mockApi({
      'GET /api/budgets/2026-09': { body: budget },
      'GET /api/accounts': { body: [] },
      'GET /api/categories': { body: categories },
      'PUT /api/budgets/2026-09/c2': { body: { ...budget.items[0], amount: '12000.00' } },
    });
    renderApp(<BudgetPage />);

    const input = await screen.findByLabelText('Бюджет: Еда');
    await userEvent.clear(input);
    await userEvent.type(input, '12000{Enter}');

    await waitFor(() => expect(api.find('PUT', '/api/budgets/2026-09/c2')).toHaveLength(1));
    expect(api.find('PUT', '/api/budgets/2026-09/c2')[0].body).toEqual({ amount: '12000' });
  });

  it('добавление строки: категории только расходов, ещё не имеющие бюджета', async () => {
    const api = mockApi({
      'GET /api/budgets/2026-09': { body: budget },
      'GET /api/accounts': { body: [] },
      'GET /api/categories': { body: categories },
      'PUT /api/budgets/2026-09/c4': {
        body: {
          categoryId: 'c4',
          categoryName: 'Развлечения',
          amount: '2000.00',
          spent: '0.00',
          remaining: '2000.00',
          usedPercent: '0.00',
          overBudget: false,
        },
      },
    });
    renderApp(<BudgetPage />);
    await screen.findByText('Еда', { selector: 'td' });

    await userEvent.click(screen.getByRole('combobox', { name: 'Категория расходов' }));
    const options = (await screen.findAllByRole('option')).map((o) => o.textContent);
    expect(options).toEqual(['Развлечения']);
    await userEvent.click(screen.getByRole('option', { name: 'Развлечения' }));
    await userEvent.type(screen.getByLabelText('Сумма, ₽'), '2000');
    await userEvent.click(screen.getByRole('button', { name: 'Добавить' }));

    await waitFor(() => expect(api.find('PUT', '/api/budgets/2026-09/c4')).toHaveLength(1));
    expect(api.find('PUT', '/api/budgets/2026-09/c4')[0].body).toEqual({ amount: '2000' });
    expect(api.find('GET', '/api/categories')[0].query.get('type')).toBe('EXPENSE');
  });

  it('удаление строки бюджета', async () => {
    const api = mockApi({
      'GET /api/budgets/2026-09': { body: budget },
      'GET /api/accounts': { body: [] },
      'GET /api/categories': { body: categories },
      'DELETE /api/budgets/2026-09/c3': { status: 204 },
    });
    renderApp(<BudgetPage />);

    await userEvent.click(await screen.findByRole('button', { name: 'Удалить бюджет Транспорт' }));

    await screen.findByText('Бюджет удалён');
    expect(api.find('DELETE', '/api/budgets/2026-09/c3')).toHaveLength(1);
    expect(within(screen.getByRole('table', { name: 'Бюджет по категориям' })).getAllByRole('row').length).toBeGreaterThan(1);
  });

  it('переключатель контура запрашивает бюджет общего счёта', async () => {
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
      'GET /api/categories': { body: categories },
      'GET /api/budgets/2026-09': (call) =>
        call.query.get('accountId') === 's1'
          ? { body: { month: '2026-09', items: [], totals: { budget: '0.00', spent: '0.00', remaining: '0.00' } } }
          : { body: budget },
    });
    renderApp(<BudgetPage />);
    await screen.findByText('Еда', { selector: 'td' });

    await userEvent.click(screen.getByRole('combobox', { name: 'Контур' }));
    await userEvent.click(await screen.findByRole('option', { name: 'Семья' }));

    expect(await screen.findByText('На этот месяц бюджет не задан')).toBeInTheDocument();
    expect(api.find('GET', '/api/budgets/2026-09').some((c) => c.query.get('accountId') === 's1')).toBe(true);
  });

  it('подпись «Контур» поднята, когда выбраны «Личные»', async () => {
    mockApi({
      'GET /api/budgets/2026-09': { body: budget },
      'GET /api/accounts': { body: [] },
      'GET /api/categories': { body: categories },
    });
    renderApp(<BudgetPage />);

    expect(await screen.findByRole('combobox', { name: 'Контур' })).toHaveTextContent('Личные');
    expect(screen.getByText('Контур', { selector: 'label' })).toHaveAttribute('data-shrink', 'true');
  });
});

const sharedAccount = {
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

const emptyBudget = {
  month: '2026-08',
  items: [],
  totals: { budget: '0.00', spent: '0.00', remaining: '0.00' },
};

const emptyReport = {
  month: '2026-08',
  income: '0.00',
  expense: '0.00',
  net: '0.00',
  budgetTotal: '0.00',
  uncategorizedCount: 0,
  incomeByCategory: [],
  expenseByCategory: [],
};

describe('UI-010: общий месяц и контур бюджета и отчёта', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-09-15T12:00:00'));
    localStorage.setItem('accessToken', 'jwt');
  });
  afterEach(() => vi.useRealTimers());

  it('месяц и контур с бюджета сохраняются на отчёте', async () => {
    const api = mockApi({
      'GET /api/auth/me': { body: { id: 'u1', email: 'user@example.com' } },
      'GET /api/invitations': { body: [] },
      'GET /api/accounts': { body: [sharedAccount] },
      'GET /api/categories': { body: categories },
      'GET /api/budgets/2026-09': { body: budget },
      'GET /api/budgets/2026-08': { body: emptyBudget },
      'GET /api/reports/monthly': { body: emptyReport },
    });
    const { default: App } = await import('../App');
    renderApp(<App />, '/budget');
    await screen.findByText('Еда', { selector: 'td' });

    await userEvent.click(screen.getByRole('button', { name: 'Предыдущий месяц' }));
    await screen.findByText('На этот месяц бюджет не задан');
    await userEvent.click(screen.getByRole('combobox', { name: 'Контур' }));
    await userEvent.click(await screen.findByRole('option', { name: 'Семья' }));
    await userEvent.click(screen.getByRole('link', { name: 'Отчёт' }));

    expect(await screen.findByRole('heading', { name: 'Отчёт за месяц' })).toBeInTheDocument();
    expect(screen.getByRole('combobox', { name: 'Контур' })).toHaveTextContent('Семья');
    expect(screen.getByText(/август 2026/i)).toBeInTheDocument();
    const reportCalls = api.find('GET', '/api/reports/monthly');
    expect(reportCalls.some((call) => call.query.get('month') === '2026-08' && call.query.get('accountId') === 's1')).toBe(
      true,
    );
  });

  it('недоступный общий счёт возвращает контур к личным', async () => {
    let accounts: unknown[] = [sharedAccount];
    const api = mockApi({
      'GET /api/auth/me': { body: { id: 'u1', email: 'user@example.com' } },
      'GET /api/invitations': { body: [] },
      'GET /api/accounts': () => ({ body: accounts }),
      'GET /api/categories': { body: categories },
      'GET /api/budgets/2026-09': { body: budget },
      'GET /api/reports/monthly': { body: emptyReport },
    });
    const { default: App } = await import('../App');
    renderApp(<App />, '/budget');
    await screen.findByText('Еда', { selector: 'td' });

    await userEvent.click(screen.getByRole('combobox', { name: 'Контур' }));
    await userEvent.click(await screen.findByRole('option', { name: 'Семья' }));
    accounts = [];
    await userEvent.click(screen.getByRole('link', { name: 'Отчёт' }));

    expect(await screen.findByRole('combobox', { name: 'Контур' })).toHaveTextContent('Личные');
    await waitFor(() =>
      expect(api.find('GET', '/api/reports/monthly').some((call) => call.query.get('accountId') === null)).toBe(true),
    );
  });
});
