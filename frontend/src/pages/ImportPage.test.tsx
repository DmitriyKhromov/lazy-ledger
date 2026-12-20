import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import { mockApi, problem, renderApp, tx } from '../test/utils';
import ImportPage from './ImportPage';

const accounts = [
  {
    id: 'a1',
    name: 'Карта',
    kind: 'PERSONAL',
    transactionCount: 0,
    ownerEmails: ['a@example.com'],
    partnerEmail: null,
    unreadChangeCount: 0,
    pendingInvitation: null,
    createdAt: '2026-01-01T00:00:00Z',
  },
];

const report = {
  id: 'i1',
  accountId: 'a1',
  accountName: 'Карта',
  fileName: 'statement.csv',
  importedByEmail: 'a@example.com',
  createdAt: '2026-09-30T10:00:00Z',
  periodFrom: '2026-09-01',
  periodTo: '2026-09-30',
  totalRows: 5,
  imported: 3,
  skippedDuplicates: 2,
  categorizedByRules: 1,
  unmatchedExisting: 4,
};

const csv = new File(['date;amount;description\n2026-09-10;-180.00;Кофе\n'], 'statement.csv', { type: 'text/csv' });

async function pick(accountName = 'Карта') {
  await userEvent.click(await screen.findByRole('combobox', { name: 'Счёт' }));
  await userEvent.click(await screen.findByRole('option', { name: accountName }));
}

describe('UI-004: импорт', () => {
  it('без выбранного счёта и файла кнопка «Загрузить» недоступна', async () => {
    mockApi({ 'GET /api/accounts': { body: accounts }, 'GET /api/imports': { body: [] } });
    renderApp(<ImportPage />);

    const button = await screen.findByRole('button', { name: 'Загрузить' });
    expect(button).toBeDisabled();

    await pick();
    expect(button).toBeDisabled();

    await userEvent.upload(screen.getByLabelText('Файл выписки'), csv);
    expect(button).toBeEnabled();
  });

  it('успех: карточка отчёта и ссылка на операции счёта', async () => {
    const api = mockApi({
      'GET /api/accounts': { body: accounts },
      'GET /api/imports': { body: [] },
      'POST /api/imports': { status: 201, body: report },
      'GET /api/transfers/suggestions': { body: [] },
    });
    renderApp(<ImportPage />);

    await pick();
    await userEvent.upload(screen.getByLabelText('Файл выписки'), csv);
    await userEvent.click(screen.getByRole('button', { name: 'Загрузить' }));

    const card = await screen.findByLabelText('Отчёт об импорте');
    expect(within(card).getByText('01.09.2026 – 30.09.2026')).toBeInTheDocument();
    for (const label of ['Строк в файле', 'Добавлено', 'Пропущено как дубли', 'Разнесено по правилам', 'Не найдено в файле']) {
      expect(within(card).getByText(label)).toBeInTheDocument();
    }
    expect(within(card).getByText('Добавлено').closest('tr')).toHaveTextContent('3');
    expect(within(card).getByText('Пропущено как дубли').closest('tr')).toHaveTextContent('2');
    expect(within(card).getByRole('link', { name: /операциям счёта/ })).toHaveAttribute(
      'href',
      '/transactions?accountId=a1',
    );
    const body = api.find('POST', '/api/imports')[0].body as Record<string, unknown>;
    expect(body.accountId).toBe('a1');
    expect(body.file).toBeInstanceOf(File);
    // история обновилась
    expect(api.find('GET', '/api/imports').length).toBeGreaterThanOrEqual(2);
  });

  it('IMPORT_VALIDATION_FAILED: номера строк, сообщения и пометка «ничего не импортировано»', async () => {
    mockApi({
      'GET /api/accounts': { body: accounts },
      'GET /api/imports': { body: [] },
      'POST /api/imports': problem(400, 'IMPORT_VALIDATION_FAILED', 'Файл не прошёл проверку', {
        totalErrors: 150,
        importErrors: [
          { line: 3, code: 'INVALID_DATE', message: 'Несуществующая дата: «2026-13-01»' },
          { line: 7, code: 'ZERO_AMOUNT', message: 'Сумма операции не может быть равна нулю' },
        ],
      }),
    });
    renderApp(<ImportPage />);

    await pick();
    await userEvent.upload(screen.getByLabelText('Файл выписки'), csv);
    await userEvent.click(screen.getByRole('button', { name: 'Загрузить' }));

    const table = await screen.findByRole('table', { name: 'Ошибки файла' });
    const rows = within(table).getAllByRole('row');
    expect(rows).toHaveLength(3);
    expect(rows[1]).toHaveTextContent('3');
    expect(rows[1]).toHaveTextContent('INVALID_DATE');
    expect(rows[1]).toHaveTextContent('Несуществующая дата');
    expect(rows[2]).toHaveTextContent('7');
    expect(screen.getByText(/ничего не импортировано/)).toHaveTextContent('Ошибок: 150');
    expect(screen.getByText('Показаны первые 2 из 150 ошибок.')).toBeInTheDocument();
    expect(screen.queryByLabelText('Отчёт об импорте')).not.toBeInTheDocument();
  });

  it('другая ошибка сервера показывается сообщением', async () => {
    mockApi({
      'GET /api/accounts': { body: accounts },
      'GET /api/imports': { body: [] },
      'POST /api/imports': problem(413, 'FILE_TOO_LARGE', 'Файл больше 5 МБ'),
    });
    renderApp(<ImportPage />);

    await pick();
    await userEvent.upload(screen.getByLabelText('Файл выписки'), csv);
    await userEvent.click(screen.getByRole('button', { name: 'Загрузить' }));

    expect(await screen.findByText('Файл больше 5 МБ')).toBeInTheDocument();
  });

  it('показывает историю импортов', async () => {
    mockApi({ 'GET /api/accounts': { body: accounts }, 'GET /api/imports': { body: [report] } });
    renderApp(<ImportPage />);

    const history = await screen.findByRole('table', { name: 'История импортов' });
    expect(await within(history).findByText('statement.csv')).toBeInTheDocument();
    expect(within(history).getByText('01.09.2026 – 30.09.2026')).toBeInTheDocument();
    expect(within(history).getByText('a@example.com')).toBeInTheDocument();
  });

  it('общий счёт: пометка в выборе, email загрузившего и без поиска переводов', async () => {
    const shared = {
      ...accounts[0],
      id: 's1',
      name: 'Семья',
      kind: 'SHARED',
    };
    const api = mockApi({
      'GET /api/accounts': { body: [...accounts, shared] },
      'GET /api/imports': {
        body: [{ ...report, id: 'i2', accountId: 's1', accountName: 'Семья', importedByEmail: 'partner@example.com' }],
      },
      'POST /api/imports': { status: 201, body: { ...report, accountId: 's1', accountName: 'Семья' } },
    });
    renderApp(<ImportPage />);

    await userEvent.click(await screen.findByRole('combobox', { name: 'Счёт' }));
    expect(await screen.findByRole('option', { name: 'Семья (общий)' })).toBeInTheDocument();
    await userEvent.click(screen.getByRole('option', { name: 'Семья (общий)' }));
    await userEvent.upload(screen.getByLabelText('Файл выписки'), csv);
    await userEvent.click(screen.getByRole('button', { name: 'Загрузить' }));

    await screen.findByLabelText('Отчёт об импорте');
    expect(screen.queryByLabelText('Поиск переводов')).not.toBeInTheDocument();
    expect(api.find('GET', '/api/transfers/suggestions')).toHaveLength(0);
    const history = screen.getByRole('table', { name: 'История импортов' });
    expect(within(history).getByText('partner@example.com')).toBeInTheDocument();
  });

  it('после выхода общий счёт пропадает из выбора', async () => {
    mockApi({
      'GET /api/accounts': { body: accounts },
      'GET /api/imports': { body: [] },
    });
    renderApp(<ImportPage />);

    await userEvent.click(await screen.findByRole('combobox', { name: 'Счёт' }));
    expect(await screen.findByRole('option', { name: 'Карта' })).toBeInTheDocument();
    expect(screen.queryByRole('option', { name: 'Семья (общий)' })).not.toBeInTheDocument();
  });

  describe('поиск переводов после загрузки', () => {
    const pair = (n: number) => ({
      outgoing: tx({ id: `o${n}`, accountName: 'Карта', amount: '-5000.00', description: `Перевод ${n}` }),
      incoming: tx({ id: `n${n}`, accountId: 'a2', accountName: 'Накопительный', amount: '5000.00', description: `Пополнение ${n}` }),
    });

    async function upload() {
      await pick();
      await userEvent.upload(screen.getByLabelText('Файл выписки'), csv);
      await userEvent.click(screen.getByRole('button', { name: 'Загрузить' }));
      return screen.findByLabelText('Отчёт об импорте');
    }

    const base = {
      'GET /api/accounts': { body: accounts },
      'GET /api/imports': { body: [] },
      'POST /api/imports': { status: 201, body: report },
    };

    it('после успешного импорта уходит запрос поиска с importId импорта', async () => {
      const api = mockApi({ ...base, 'GET /api/transfers/suggestions': { body: [] } });
      renderApp(<ImportPage />);
      await upload();

      expect(await screen.findByText('Переводов не найдено')).toBeInTheDocument();
      const calls = api.find('GET', '/api/transfers/suggestions');
      expect(calls).toHaveLength(1);
      expect(calls[0].query.get('importId')).toBe('i1');
    });

    it('две пары: «Найдено 2 возможных перевода», «Проверить» открывает диалог с этими парами', async () => {
      const api = mockApi({ ...base, 'GET /api/transfers/suggestions': { body: [pair(1), pair(2)] } });
      renderApp(<ImportPage />);
      const card = await upload();

      expect(await within(card).findByText('Найдено 2 возможных перевода')).toBeInTheDocument();
      await userEvent.click(within(card).getByRole('button', { name: 'Проверить' }));

      const table = await screen.findByRole('table', { name: 'Предложения переводов' });
      expect(await within(table).findByText(/Перевод 1/)).toBeInTheDocument();
      expect(within(table).getByText(/Перевод 2/)).toBeInTheDocument();
      expect(within(table).getAllByRole('button', { name: 'Подтвердить' })).toHaveLength(2);
      // диалог тоже запрашивает только пары этого импорта
      const calls = api.find('GET', '/api/transfers/suggestions');
      expect(calls.length).toBeGreaterThanOrEqual(2);
      expect(calls.every((c) => c.query.get('importId') === 'i1')).toBe(true);
    });

    it('склонение: одна пара — «Найдено 1 возможный перевод»', async () => {
      mockApi({ ...base, 'GET /api/transfers/suggestions': { body: [pair(1)] } });
      renderApp(<ImportPage />);
      const card = await upload();
      expect(await within(card).findByText('Найдено 1 возможный перевод')).toBeInTheDocument();
    });

    it('подтверждение пары создаёт перевод и уменьшает число найденных', async () => {
      let remaining = [pair(1), pair(2)];
      const api = mockApi({
        ...base,
        'GET /api/transfers/suggestions': () => ({ body: remaining }),
        'POST /api/transfers': (call) => {
          const confirmed = (call.body as { outgoingTransactionId: string }).outgoingTransactionId;
          remaining = remaining.filter((p) => p.outgoing.id !== confirmed);
          return { status: 201, body: { id: 't1', outgoing: pair(1).outgoing, incoming: pair(1).incoming } };
        },
      });
      renderApp(<ImportPage />);
      const card = await upload();
      await userEvent.click(await within(card).findByRole('button', { name: 'Проверить' }));

      const table = await screen.findByRole('table', { name: 'Предложения переводов' });
      await userEvent.click(within(table).getAllByRole('button', { name: 'Подтвердить' })[0]);

      expect(api.find('POST', '/api/transfers')[0].body).toEqual({
        outgoingTransactionId: 'o1',
        incomingTransactionId: 'n1',
      });
      expect(await within(card).findByText('Найдено 1 возможный перевод')).toBeInTheDocument();
    });

    it('ошибка поиска: предупреждение, отчёт остаётся, «Повторить поиск» отправляет запрос снова', async () => {
      let attempt = 0;
      const api = mockApi({
        ...base,
        'GET /api/transfers/suggestions': () =>
          attempt++ === 0 ? problem(500, 'INTERNAL_ERROR', 'Сервис временно недоступен') : { body: [pair(1)] },
      });
      renderApp(<ImportPage />);
      const card = await upload();

      expect(await within(card).findByText(/Не удалось выполнить поиск переводов/)).toHaveTextContent(
        'Сервис временно недоступен',
      );
      expect(within(card).getByText('Добавлено').closest('tr')).toHaveTextContent('3');

      await userEvent.click(within(card).getByRole('button', { name: 'Повторить поиск' }));
      expect(await within(card).findByText('Найдено 1 возможный перевод')).toBeInTheDocument();
      expect(api.find('GET', '/api/transfers/suggestions')).toHaveLength(2);
    });

    it('во время поиска показан индикатор «Ищем переводы…»', async () => {
      let release: (() => void) | undefined;
      mockApi({
        ...base,
        'GET /api/transfers/suggestions': () => new Promise((resolve) => (release = () => resolve({ body: [] }))),
      });
      renderApp(<ImportPage />);
      const card = await upload();

      expect(await within(card).findByText('Ищем переводы…')).toBeInTheDocument();
      release?.();
      expect(await within(card).findByText('Переводов не найдено')).toBeInTheDocument();
      expect(within(card).queryByText('Ищем переводы…')).not.toBeInTheDocument();
    });

    it('imported = 0: поиск не запускается и строки о переводах нет', async () => {
      const api = mockApi({
        ...base,
        'POST /api/imports': { status: 201, body: { ...report, imported: 0, skippedDuplicates: 5 } },
        'GET /api/transfers/suggestions': { body: [pair(1)] },
      });
      renderApp(<ImportPage />);
      const card = await upload();

      expect(within(card).getByText('Добавлено').closest('tr')).toHaveTextContent('0');
      expect(within(card).queryByText(/перевод/i)).not.toBeInTheDocument();
      expect(api.find('GET', '/api/transfers/suggestions')).toHaveLength(0);
    });
  });
});
