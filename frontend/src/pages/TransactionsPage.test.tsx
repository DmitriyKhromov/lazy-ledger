import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import { mockApi, norm, problem, renderApp, tx, txPage } from '../test/utils';
import TransactionsPage from './TransactionsPage';

const accounts = [
  {
    id: 'a1',
    name: 'Карта',
    kind: 'PERSONAL',
    transactionCount: 3,
    ownerEmails: ['a@example.com'],
    partnerEmail: null,
    unreadChangeCount: 0,
    pendingInvitation: null,
    createdAt: '2026-01-01T00:00:00Z',
  },
  {
    id: 'a2',
    name: 'Наличные',
    kind: 'PERSONAL',
    transactionCount: 1,
    ownerEmails: ['a@example.com'],
    partnerEmail: null,
    unreadChangeCount: 0,
    pendingInvitation: null,
    createdAt: '2026-01-02T00:00:00Z',
  },
];
const categories = [
  { id: 'c1', name: 'Зарплата', type: 'INCOME' },
  { id: 'c2', name: 'Еда', type: 'EXPENSE' },
  { id: 'c3', name: 'Транспорт', type: 'EXPENSE' },
];

const base = {
  'GET /api/accounts': { body: accounts },
  'GET /api/categories': { body: categories },
};

function rowFor(description: string) {
  return screen.getByText(description).closest('tr')!;
}

describe('UI-005: операции', () => {
  it('120 операций: 50 строк в таблице и пагинатор на 3 страницы', async () => {
    const content = Array.from({ length: 50 }, (_, i) => tx({ id: `t${i}`, description: `Операция ${i}` }));
    const api = mockApi({
      ...base,
      'GET /api/transactions': { body: txPage(content, { totalElements: 120, totalPages: 3 }) },
    });
    renderApp(<TransactionsPage />);

    await screen.findByText('Операция 0');
    const table = screen.getByRole('table', { name: 'Операции' });
    expect(within(table).getAllByRole('row')).toHaveLength(51);
    expect(screen.getByText('1–50 из 120')).toBeInTheDocument();
    expect(api.find('GET', '/api/transactions')[0].query.get('size')).toBe('50');
    expect(api.find('GET', '/api/transactions')[0].query.get('sort')).toBe('bookedOn,desc');

    await userEvent.click(screen.getByRole('button', { name: /следующая страница/i }));
    await waitFor(() =>
      expect(api.find('GET', '/api/transactions').some((c) => c.query.get('page') === '1')).toBe(true),
    );
  });

  it('клик по заголовку «Сумма»: sort=amount,asc, затем amount,desc', async () => {
    const api = mockApi({ ...base, 'GET /api/transactions': { body: txPage([tx()]) } });
    renderApp(<TransactionsPage />);
    await screen.findByText('Кофе');

    const header = screen.getByRole('button', { name: 'Сумма' });
    await userEvent.click(header);
    await waitFor(() =>
      expect(api.find('GET', '/api/transactions').some((c) => c.query.get('sort') === 'amount,asc')).toBe(true),
    );
    await userEvent.click(header);
    await waitFor(() =>
      expect(api.find('GET', '/api/transactions').some((c) => c.query.get('sort') === 'amount,desc')).toBe(true),
    );
  });

  it('суммы в формате ru-RU с ₽, даты ДД.ММ.ГГГГ', async () => {
    mockApi({
      ...base,
      'GET /api/transactions': {
        body: txPage([
          tx({ id: 't1', amount: '-1234.50', description: 'Покупка' }),
          tx({ id: 't2', amount: '150000.00', description: 'Зарплата', bookedOn: '2026-09-25' }),
        ]),
      },
    });
    renderApp(<TransactionsPage />);

    await screen.findByText('Покупка');
    expect(norm(rowFor('Покупка').textContent)).toContain('-1 234,50 ₽');
    expect(rowFor('Покупка')).toHaveTextContent('10.09.2026');
    expect(norm(rowFor('Зарплата').textContent)).toContain('150 000,00 ₽');
    expect(rowFor('Зарплата')).toHaveTextContent('25.09.2026');
  });

  it('смена категории в ячейке отправляет PATCH, список категорий соответствует знаку суммы', async () => {
    const api = mockApi({
      ...base,
      'GET /api/transactions': { body: txPage([tx()]) },
      'PATCH /api/transactions/t1': { body: tx({ categoryId: 'c2', categoryName: 'Еда' }) },
    });
    renderApp(<TransactionsPage />);
    await screen.findByText('Кофе');

    await userEvent.click(screen.getByRole('combobox', { name: 'Категория: Кофе' }));
    const options = (await screen.findAllByRole('option')).map((o) => o.textContent);
    expect(options).toEqual(['Без категории', 'Еда', 'Транспорт']);
    await userEvent.click(screen.getByRole('option', { name: 'Еда' }));

    await waitFor(() => expect(api.find('PATCH', '/api/transactions/t1')).toHaveLength(1));
    expect(api.find('PATCH', '/api/transactions/t1')[0].body).toEqual({ categoryId: 'c2' });
    await waitFor(() => expect(screen.getByRole('combobox', { name: 'Категория: Кофе' })).toHaveTextContent('Еда'));
  });

  it('CATEGORY_TYPE_MISMATCH: изменение откатывается и показано уведомление', async () => {
    mockApi({
      ...base,
      'GET /api/transactions': { body: txPage([tx()]) },
      'PATCH /api/transactions/t1': problem(409, 'CATEGORY_TYPE_MISMATCH', 'Тип категории не соответствует знаку суммы'),
    });
    renderApp(<TransactionsPage />);
    await screen.findByText('Кофе');

    await userEvent.click(screen.getByRole('combobox', { name: 'Категория: Кофе' }));
    await userEvent.click(await screen.findByRole('option', { name: 'Еда' }));

    expect(await screen.findByText('Тип категории не соответствует знаку суммы')).toBeInTheDocument();
    await waitFor(() =>
      expect(screen.getByRole('combobox', { name: 'Категория: Кофе' })).toHaveTextContent('Без категории'),
    );
  });

  it('для перевода ячейка показывает метку «Перевод», «Снять отметку» удаляет перевод', async () => {
    const api = mockApi({
      ...base,
      'GET /api/transactions': { body: txPage([tx({ transferId: 'tr1', description: 'Перевод себе' })]) },
      'DELETE /api/transfers/tr1': { status: 204 },
    });
    renderApp(<TransactionsPage />);
    await screen.findByText('Перевод себе');

    const row = rowFor('Перевод себе');
    expect(within(row).getByText('Перевод')).toBeInTheDocument();
    expect(within(row).queryByRole('combobox')).not.toBeInTheDocument();
    await userEvent.click(within(row).getByRole('button', { name: 'Снять отметку' }));

    await screen.findByText('Отметка о переводе снята');
    expect(api.find('DELETE', '/api/transfers/tr1')).toHaveLength(1);
  });

  it('массовое назначение: недоступно при выборе доходов и расходов вместе', async () => {
    const api = mockApi({
      ...base,
      'GET /api/transactions': {
        body: txPage([
          tx({ id: 't1', description: 'Кофе', amount: '-100.00' }),
          tx({ id: 't2', description: 'Метро', amount: '-50.00' }),
          tx({ id: 't3', description: 'Зарплата', amount: '5000.00' }),
        ]),
      },
      'POST /api/transactions/categorize': { body: { updated: 2 } },
    });
    renderApp(<TransactionsPage />);
    await screen.findByText('Кофе');

    await userEvent.click(screen.getByRole('checkbox', { name: 'Выбрать: Кофе' }));
    await userEvent.click(screen.getByRole('checkbox', { name: 'Выбрать: Метро' }));
    await userEvent.click(screen.getByRole('combobox', { name: 'Категория для выбранных' }));
    await userEvent.click(await screen.findByRole('option', { name: 'Еда' }));
    expect(screen.getByRole('button', { name: 'Назначить категорию' })).toBeEnabled();

    // добавляем доход: выбор неоднороден
    await userEvent.click(screen.getByRole('checkbox', { name: 'Выбрать: Зарплата' }));
    expect(screen.getByRole('button', { name: 'Назначить категорию' })).toBeDisabled();
    await userEvent.click(screen.getByRole('checkbox', { name: 'Выбрать: Зарплата' }));
    expect(screen.getByRole('button', { name: 'Назначить категорию' })).toBeEnabled();

    await userEvent.click(screen.getByRole('button', { name: 'Назначить категорию' }));
    await screen.findByText('Обновлено операций: 2');
    expect(api.find('POST', '/api/transactions/categorize')[0].body).toEqual({
      transactionIds: ['t1', 't2'],
      categoryId: 'c2',
    });
  });

  it('«Отметить как перевод» доступно для ровно двух операций: расход и доход', async () => {
    const api = mockApi({
      ...base,
      'GET /api/transactions': {
        body: txPage([
          tx({ id: 't1', description: 'Исходящий', amount: '-500.00' }),
          tx({ id: 't2', description: 'Входящий', amount: '500.00', accountId: 'a2', accountName: 'Наличные' }),
          tx({ id: 't3', description: 'Ещё расход', amount: '-1.00' }),
        ]),
      },
      'POST /api/transfers': { status: 201, body: { id: 'tr1' } },
    });
    renderApp(<TransactionsPage />);
    await screen.findByText('Исходящий');

    await userEvent.click(screen.getByRole('checkbox', { name: 'Выбрать: Исходящий' }));
    expect(screen.getByRole('button', { name: 'Отметить как перевод' })).toBeDisabled();
    await userEvent.click(screen.getByRole('checkbox', { name: 'Выбрать: Входящий' }));
    expect(screen.getByRole('button', { name: 'Отметить как перевод' })).toBeEnabled();
    await userEvent.click(screen.getByRole('checkbox', { name: 'Выбрать: Ещё расход' }));
    expect(screen.getByRole('button', { name: 'Отметить как перевод' })).toBeDisabled();
    await userEvent.click(screen.getByRole('checkbox', { name: 'Выбрать: Ещё расход' }));

    await userEvent.click(screen.getByRole('button', { name: 'Отметить как перевод' }));
    await screen.findByText('Операции отмечены как перевод');
    expect(api.find('POST', '/api/transfers')[0].body).toEqual({
      outgoingTransactionId: 't1',
      incomingTransactionId: 't2',
    });
  });

  it('операции общего счёта нельзя отметить как перевод', async () => {
    const shared = {
      id: 's1',
      name: 'Семья',
      kind: 'SHARED',
      transactionCount: 2,
      ownerEmails: ['a@example.com', 'partner@example.com'],
      partnerEmail: 'partner@example.com',
      unreadChangeCount: 0,
      pendingInvitation: null,
      createdAt: '2026-01-03T00:00:00Z',
    };
    mockApi({
      'GET /api/accounts': { body: [...accounts, shared] },
      'GET /api/categories': { body: categories },
      'GET /api/transactions': {
        body: txPage([
          tx({ id: 't1', description: 'Общий расход', amount: '-500.00', accountId: 's1', accountName: 'Семья' }),
          tx({ id: 't2', description: 'Личный доход', amount: '500.00' }),
        ]),
      },
    });
    renderApp(<TransactionsPage />);
    await screen.findByText('Общий расход');

    await userEvent.click(screen.getByRole('combobox', { name: 'Счёт' }));
    expect(await screen.findByRole('option', { name: 'Семья (общий)' })).toBeInTheDocument();
    await userEvent.keyboard('{Escape}');

    await userEvent.click(screen.getByRole('checkbox', { name: 'Выбрать: Общий расход' }));
    await userEvent.click(screen.getByRole('checkbox', { name: 'Выбрать: Личный доход' }));
    expect(screen.getByRole('button', { name: 'Отметить как перевод' })).toBeDisabled();
  });

  it('после выхода общий счёт пропадает из фильтра', async () => {
    mockApi({
      ...base,
      'GET /api/transactions': { body: txPage([tx()]) },
    });
    renderApp(<TransactionsPage />);
    await screen.findByText('Кофе');

    await userEvent.click(screen.getByRole('combobox', { name: 'Счёт' }));
    expect(await screen.findByRole('option', { name: 'Карта' })).toBeInTheDocument();
    expect(screen.queryByRole('option', { name: 'Семья (общий)' })).not.toBeInTheDocument();
  });

  it('«Найти переводы»: диалог предложений, «Подтвердить» создаёт перевод', async () => {
    const out = tx({ id: 't1', description: 'Перевод на накопительный', amount: '-5000.00' });
    const inc = tx({
      id: 't2',
      description: 'Пополнение',
      amount: '5000.00',
      accountId: 'a2',
      accountName: 'Накопительный',
    });
    const api = mockApi({
      ...base,
      'GET /api/transactions': { body: txPage([out, inc]) },
      'GET /api/transfers/suggestions': { body: [{ outgoing: out, incoming: inc }] },
      'POST /api/transfers': { status: 201, body: { id: 'tr1' } },
    });
    renderApp(<TransactionsPage />);
    await screen.findByText('Пополнение');

    await userEvent.click(screen.getByRole('button', { name: 'Найти переводы' }));
    const dialog = await screen.findByRole('dialog');
    expect(await within(dialog).findByText(/Накопительный: Пополнение/)).toBeInTheDocument();
    await userEvent.click(within(dialog).getByRole('button', { name: 'Подтвердить' }));

    await waitFor(() => expect(api.find('POST', '/api/transfers')).toHaveLength(1));
    expect(api.find('POST', '/api/transfers')[0].body).toEqual({
      outgoingTransactionId: 't1',
      incomingTransactionId: 't2',
    });
    expect(await within(dialog).findByText(/Предложений нет/)).toBeInTheDocument();
  });

  it('диалог предложений: расход 10.09.2026 и приход 11.09.2026 — в строке обе даты', async () => {
    const out = tx({ id: 't1', description: 'Перевод на накопительный', amount: '-5000.00', bookedOn: '2026-09-10' });
    const inc = tx({
      id: 't2',
      description: 'Пополнение',
      amount: '5000.00',
      accountId: 'a2',
      accountName: 'Накопительный',
      bookedOn: '2026-09-11',
    });
    mockApi({
      ...base,
      'GET /api/transactions': { body: txPage([out]) },
      'GET /api/transfers/suggestions': { body: [{ outgoing: out, incoming: inc }] },
    });
    renderApp(<TransactionsPage />);
    await screen.findByText('Перевод на накопительный');

    await userEvent.click(screen.getByRole('button', { name: 'Найти переводы' }));
    const dialog = await screen.findByRole('dialog');
    const row = (await within(dialog).findByText(/Накопительный: Пополнение/)).closest('tr')!;
    expect(row).toHaveTextContent('10.09.2026');
    expect(row).toHaveTextContent('11.09.2026');
  });

  it('диалог предложений: обе операции в один день — в строке две даты 10.09.2026', async () => {
    const out = tx({ id: 't1', description: 'Перевод на накопительный', amount: '-5000.00', bookedOn: '2026-09-10' });
    const inc = tx({
      id: 't2',
      description: 'Пополнение',
      amount: '5000.00',
      accountId: 'a2',
      accountName: 'Накопительный',
      bookedOn: '2026-09-10',
    });
    mockApi({
      ...base,
      'GET /api/transactions': { body: txPage([out]) },
      'GET /api/transfers/suggestions': { body: [{ outgoing: out, incoming: inc }] },
    });
    renderApp(<TransactionsPage />);
    await screen.findByText('Перевод на накопительный');

    await userEvent.click(screen.getByRole('button', { name: 'Найти переводы' }));
    const dialog = await screen.findByRole('dialog');
    const row = (await within(dialog).findByText(/Накопительный: Пополнение/)).closest('tr')!;
    expect(within(row).getAllByText('10.09.2026')).toHaveLength(2);
  });

  it('фильтры отправляются на сервер; поиск уходит с задержкой', async () => {
    const api = mockApi({ ...base, 'GET /api/transactions': { body: txPage([tx()]) } });
    renderApp(<TransactionsPage />);
    await screen.findByText('Кофе');

    await userEvent.click(screen.getByRole('checkbox', { name: 'Без категории' }));
    await waitFor(() =>
      expect(api.find('GET', '/api/transactions').some((c) => c.query.get('uncategorized') === 'true')).toBe(true),
    );

    await userEvent.type(screen.getByLabelText('Поиск по описанию'), 'кофе');
    expect(api.find('GET', '/api/transactions').some((c) => c.query.get('q') !== null)).toBe(false);
    await waitFor(
      () => expect(api.find('GET', '/api/transactions').some((c) => c.query.get('q') === 'кофе')).toBe(true),
      { timeout: 2000 },
    );
    // по одному запросу на каждый итоговый набор фильтров: набор букв не порождает лавины запросов
    const withQuery = api.find('GET', '/api/transactions').filter((c) => c.query.get('q') !== null);
    expect(withQuery).toHaveLength(1);
  });

  it('параметры адреса задают начальные фильтры (accountId, uncategorized, период)', async () => {
    const api = mockApi({ ...base, 'GET /api/transactions': { body: txPage([]) } });
    renderApp(
      <TransactionsPage />,
      '/transactions?accountId=a1&uncategorized=true&from=2026-09-01&to=2026-09-30',
    );

    await screen.findByText('Операций не найдено');
    const query = api.find('GET', '/api/transactions')[0].query;
    expect(query.get('accountId')).toBe('a1');
    expect(query.get('uncategorized')).toBe('true');
    expect(query.get('from')).toBe('2026-09-01');
    expect(query.get('to')).toBe('2026-09-30');
  });

  it('ошибка загрузки показывает сообщение сервера', async () => {
    mockApi({ ...base, 'GET /api/transactions': problem(400, 'VALIDATION_ERROR', 'Размер страницы от 1 до 200') });
    renderApp(<TransactionsPage />);

    expect(await screen.findByText('Размер страницы от 1 до 200')).toBeInTheDocument();
  });
});
