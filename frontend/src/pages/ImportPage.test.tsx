import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import { mockApi, problem, renderApp } from '../test/utils';
import ImportPage from './ImportPage';

const accounts = [{ id: 'a1', name: 'Карта', transactionCount: 0, createdAt: '2026-01-01T00:00:00Z' }];

const report = {
  id: 'i1',
  accountId: 'a1',
  accountName: 'Карта',
  fileName: 'statement.csv',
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
  });
});
