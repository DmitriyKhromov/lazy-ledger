import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mockApi, norm, renderApp } from '../test/utils';
import ReportPage from './ReportPage';

const report = {
  month: '2026-09',
  income: '150000.00',
  expense: '6180.00',
  net: '143820.00',
  budgetTotal: '10400.00',
  uncategorizedCount: 3,
  incomeByCategory: [
    { categoryId: 'c1', categoryName: 'Зарплата', amount: '150000.00', sharePercent: '100.00', transactionCount: 1 },
  ],
  expenseByCategory: [
    {
      categoryId: 'c2',
      categoryName: 'Еда',
      amount: '5500.00',
      sharePercent: '89.00',
      transactionCount: 2,
      budget: '10000.00',
      remaining: '4500.00',
      overBudget: false,
    },
    {
      categoryId: 'c3',
      categoryName: 'Транспорт',
      amount: '500.00',
      sharePercent: '8.09',
      transactionCount: 1,
      budget: '400.00',
      remaining: '-100.00',
      overBudget: true,
    },
    {
      categoryId: null,
      categoryName: 'Без категории',
      amount: '180.00',
      sharePercent: '2.91',
      transactionCount: 3,
      budget: null,
      remaining: null,
      overBudget: false,
    },
  ],
};

const emptyReport = {
  month: '2026-09',
  income: '0.00',
  expense: '0.00',
  net: '0.00',
  budgetTotal: '0.00',
  uncategorizedCount: 0,
  incomeByCategory: [],
  expenseByCategory: [],
};

describe('UI-007: отчёт за месяц', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-09-15T12:00:00'));
  });
  afterEach(() => vi.useRealTimers());

  it('карточки доходов, расходов и итога', async () => {
    const api = mockApi({ 'GET /api/accounts': { body: [] }, 'GET /api/reports/monthly': { body: report } });
    renderApp(<ReportPage />);

    await screen.findByTestId('summary-Доходы');
    expect(api.find('GET', '/api/reports/monthly')[0].query.get('month')).toBe('2026-09');
    expect(norm(screen.getByTestId('summary-Доходы').textContent)).toBe('150 000,00 ₽');
    expect(norm(screen.getByTestId('summary-Расходы').textContent)).toBe('-6 180,00 ₽');
    expect(norm(screen.getByTestId('summary-Итог').textContent)).toBe('143 820,00 ₽');
  });

  it('баннер «3 операции без категории» со ссылкой на операции месяца', async () => {
    mockApi({ 'GET /api/accounts': { body: [] }, 'GET /api/reports/monthly': { body: report } });
    renderApp(<ReportPage />);

    expect(await screen.findByText(/3 операции без категории/)).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Разнести' })).toHaveAttribute(
      'href',
      '/transactions?uncategorized=true&from=2026-09-01&to=2026-09-30',
    );
  });

  it('разбивка расходов: доли, бюджет, остаток; превышение выделено', async () => {
    mockApi({ 'GET /api/accounts': { body: [] }, 'GET /api/reports/monthly': { body: report } });
    renderApp(<ReportPage />);

    const table = await screen.findByRole('table', { name: 'Разбивка: Расходы по категориям' });
    const food = within(table).getByText('Еда').closest('tr')!;
    expect(food).not.toHaveAttribute('data-over-budget');
    expect(norm(food.textContent)).toContain('5 500,00 ₽');
    expect(norm(food.textContent)).toContain('89,00 %');
    expect(norm(food.textContent)).toContain('4 500,00 ₽');

    const transport = within(table).getByText('Транспорт').closest('tr')!;
    expect(transport).toHaveAttribute('data-over-budget', 'true');
    expect(norm(transport.textContent)).toContain('-100,00 ₽');
    expect(within(transport).getByText('Превышен')).toBeInTheDocument();

    const none = within(table).getByText('Без категории').closest('tr')!;
    expect(none).toHaveTextContent('—');
  });

  it('блок доходов и диаграмма «Факт и бюджет»', async () => {
    mockApi({ 'GET /api/accounts': { body: [] }, 'GET /api/reports/monthly': { body: report } });
    renderApp(<ReportPage />);

    expect(await screen.findByRole('table', { name: 'Разбивка: Доходы по категориям' })).toBeInTheDocument();
    expect(screen.getByLabelText('Факт и бюджет')).toBeInTheDocument();
  });

  it('пустой месяц: вместо диаграмм сообщение', async () => {
    mockApi({ 'GET /api/accounts': { body: [] }, 'GET /api/reports/monthly': { body: emptyReport } });
    renderApp(<ReportPage />);

    expect(await screen.findByText('Нет операций за этот месяц')).toBeInTheDocument();
    expect(screen.queryByLabelText('Факт и бюджет')).not.toBeInTheDocument();
    expect(screen.queryByText(/без категории/)).not.toBeInTheDocument();
    expect(screen.queryByRole('table')).not.toBeInTheDocument();
  });

  it('переключение месяца запрашивает отчёт за другой месяц', async () => {
    const api = mockApi({ 'GET /api/accounts': { body: [] }, 'GET /api/reports/monthly': { body: emptyReport } });
    renderApp(<ReportPage />);
    await screen.findByText('Нет операций за этот месяц');

    await userEvent.click(screen.getByRole('button', { name: 'Предыдущий месяц' }));

    await screen.findByText('Нет операций за этот месяц');
    const months = api.find('GET', '/api/reports/monthly').map((c) => c.query.get('month'));
    expect(months).toContain('2026-08');
  });

  it('переключатель контура запрашивает отчёт общего счёта', async () => {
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
      'GET /api/reports/monthly': (call) =>
        call.query.get('accountId') === 's1' ? { body: emptyReport } : { body: report },
    });
    renderApp(<ReportPage />);
    await screen.findByText(/3 операции без категории/);

    await userEvent.click(screen.getByRole('combobox', { name: 'Контур' }));
    await userEvent.click(await screen.findByRole('option', { name: 'Семья' }));

    expect(await screen.findByText('Нет операций за этот месяц')).toBeInTheDocument();
    expect(api.find('GET', '/api/reports/monthly').some((c) => c.query.get('accountId') === 's1')).toBe(true);
  });

  it('подпись «Контур» поднята, когда выбраны «Личные»', async () => {
    mockApi({ 'GET /api/accounts': { body: [] }, 'GET /api/reports/monthly': { body: report } });
    renderApp(<ReportPage />);

    expect(await screen.findByRole('combobox', { name: 'Контур' })).toHaveTextContent('Личные');
    expect(screen.getByText('Контур', { selector: 'label' })).toHaveAttribute('data-shrink', 'true');
  });
});

describe('UI-010: общий месяц и контур бюджета и отчёта', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-09-15T12:00:00'));
    localStorage.setItem('accessToken', 'jwt');
  });
  afterEach(() => vi.useRealTimers());

  it('месяц и контур с отчёта сохраняются на бюджете', async () => {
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
      'GET /api/auth/me': { body: { id: 'u1', email: 'user@example.com' } },
      'GET /api/invitations': { body: [] },
      'GET /api/accounts': { body: [shared] },
      'GET /api/categories': { body: [] },
      'GET /api/reports/monthly': { body: emptyReport },
      'GET /api/budgets/2026-08': {
        body: { month: '2026-08', items: [], totals: { budget: '0.00', spent: '0.00', remaining: '0.00' } },
      },
    });
    const { default: App } = await import('../App');
    renderApp(<App />, '/report');
    await screen.findByText('Нет операций за этот месяц');

    await userEvent.click(screen.getByRole('button', { name: 'Предыдущий месяц' }));
    await userEvent.click(screen.getByRole('combobox', { name: 'Контур' }));
    await userEvent.click(await screen.findByRole('option', { name: 'Семья' }));
    await userEvent.click(screen.getByRole('link', { name: 'Бюджет' }));

    expect(await screen.findByRole('heading', { name: 'Бюджет' })).toBeInTheDocument();
    expect(screen.getByRole('combobox', { name: 'Контур' })).toHaveTextContent('Семья');
    expect(screen.getByText(/август 2026/i)).toBeInTheDocument();
    expect(
      api.find('GET', '/api/budgets/2026-08').some((call) => call.query.get('accountId') === 's1'),
    ).toBe(true);
  });
});
