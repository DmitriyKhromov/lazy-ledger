import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import App from '../App';
import { mockApi, problem, renderApp } from '../test/utils';
import AccountsPage from './AccountsPage';

const accounts = [
  {
    id: 'a1',
    name: 'Карта',
    kind: 'PERSONAL',
    transactionCount: 12,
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
    transactionCount: 0,
    ownerEmails: ['a@example.com'],
    partnerEmail: null,
    unreadChangeCount: 0,
    pendingInvitation: null,
    createdAt: '2026-01-02T00:00:00Z',
  },
];

describe('UI-002: счета', () => {
  it('показывает таблицу счетов с числом операций', async () => {
    mockApi({ 'GET /api/accounts': { body: accounts }, 'GET /api/invitations': { body: [] } });
    renderApp(<AccountsPage />);

    const row = (await screen.findByText('Карта')).closest('tr')!;
    expect(within(row).getByText('12')).toBeInTheDocument();
    expect(screen.getByText('Наличные')).toBeInTheDocument();
  });

  it('создаёт счёт и перезагружает список', async () => {
    const api = mockApi({
      'GET /api/accounts': { body: accounts },
      'GET /api/invitations': { body: [] },
      'POST /api/accounts': { status: 201, body: { ...accounts[0], id: 'a3', name: 'Депозит' } },
    });
    renderApp(<AccountsPage />);

    await userEvent.click(await screen.findByRole('button', { name: 'Создать счёт' }));
    await userEvent.type(screen.getByLabelText('Название'), 'Депозит');
    await userEvent.click(screen.getByRole('button', { name: 'Сохранить' }));

    await screen.findByText('Счёт создан');
    expect(api.find('POST', '/api/accounts')[0].body).toEqual({ name: 'Депозит', kind: 'PERSONAL' });
    expect(api.find('GET', '/api/accounts').length).toBeGreaterThanOrEqual(2);
  });

  it('дубликат имени: ошибка ACCOUNT_NAME_TAKEN показана у поля', async () => {
    mockApi({
      'GET /api/accounts': { body: accounts },
      'GET /api/invitations': { body: [] },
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
      'GET /api/invitations': { body: [] },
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
      'GET /api/invitations': { body: [] },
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
    mockApi({
      'GET /api/accounts': problem(500, 'INTERNAL_ERROR', 'Что-то пошло не так'),
      'GET /api/invitations': { body: [] },
    });
    renderApp(<AccountsPage />);

    expect(await screen.findByText('Что-то пошло не так')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Повторить' })).toBeInTheDocument();
  });

  it('создаёт общий счёт и показывает тип', async () => {
    const shared = {
      ...accounts[0],
      id: 'a3',
      name: 'Семья',
      kind: 'SHARED',
      transactionCount: 0,
    };
    const api = mockApi({
      'GET /api/accounts': { body: [...accounts, shared] },
      'GET /api/invitations': { body: [] },
      'POST /api/accounts': { status: 201, body: shared },
    });
    renderApp(<AccountsPage />);

    await userEvent.click(await screen.findByRole('button', { name: 'Создать общий счёт' }));
    await userEvent.type(screen.getByLabelText('Название'), 'Семья');
    await userEvent.click(screen.getByRole('button', { name: 'Сохранить' }));

    await screen.findByText('Счёт создан');
    expect(api.find('POST', '/api/accounts')[0].body).toEqual({ name: 'Семья', kind: 'SHARED' });
    expect(await screen.findByText('Общий')).toBeInTheDocument();
  });

  it('принимает входящее приглашение', async () => {
    const invitation = {
      id: 'inv1',
      accountId: 's1',
      accountName: 'Семья',
      inviterEmail: 'owner@example.com',
      inviteeEmail: 'me@example.com',
      createdAt: '2026-09-01T00:00:00Z',
    };
    const api = mockApi({
      'GET /api/accounts': { body: accounts },
      'GET /api/invitations': { body: [invitation] },
      'POST /api/invitations/inv1/accept': { body: { ...accounts[0], id: 's1', name: 'Семья', kind: 'SHARED' } },
    });
    renderApp(<AccountsPage />);

    await userEvent.click(await screen.findByRole('button', { name: 'Принять' }));
    await screen.findByText('Приглашение принято');
    expect(api.find('POST', '/api/invitations/inv1/accept')).toHaveLength(1);
  });

  it('два владельца: после подтверждения выхода счёт пропадает из таблицы', async () => {
    const shared = {
      ...accounts[0],
      id: 's1',
      name: 'Семья',
      kind: 'SHARED',
      partnerEmail: 'partner@example.com',
      ownerEmails: ['a@example.com', 'partner@example.com'],
    };
    let listed = [...accounts, shared];
    const api = mockApi({
      'GET /api/accounts': () => ({ body: listed }),
      'GET /api/invitations': { body: [] },
      'POST /api/accounts/s1/leave': () => {
        listed = accounts;
        return { status: 204 };
      },
    });
    renderApp(<AccountsPage />);

    await userEvent.click(await screen.findByRole('button', { name: 'Выйти из Семья' }));
    const dialog = await screen.findByRole('dialog');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Выйти' }));
    await screen.findByText('Вы вышли из общего счёта');
    expect(api.find('POST', '/api/accounts/s1/leave')).toHaveLength(1);
    expect(screen.queryByText('Семья')).not.toBeInTheDocument();
  });

  it('отправляет приглашение и показывает email приглашённого', async () => {
    const shared = {
      ...accounts[0],
      id: 's1',
      name: 'Семья',
      kind: 'SHARED',
      partnerEmail: null,
      pendingInvitation: null,
    };
    let listed: unknown[] = [...accounts, shared];
    const api = mockApi({
      'GET /api/accounts': () => ({ body: listed }),
      'GET /api/invitations': { body: [] },
      'POST /api/accounts/s1/invitations': () => {
        listed = [
          ...accounts,
          {
            ...shared,
            pendingInvitation: {
              id: 'inv1',
              inviteeEmail: 'partner@example.com',
              createdAt: '2026-09-01T00:00:00Z',
            },
          },
        ];
        return {
          status: 201,
          body: {
            id: 'inv1',
            accountId: 's1',
            accountName: 'Семья',
            inviterEmail: 'a@example.com',
            inviteeEmail: 'partner@example.com',
            createdAt: '2026-09-01T00:00:00Z',
          },
        };
      },
    });
    renderApp(<AccountsPage />);

    await userEvent.click(await screen.findByRole('button', { name: 'Пригласить на Семья' }));
    await userEvent.type(screen.getByLabelText('Email'), 'partner@example.com');
    await userEvent.click(screen.getByRole('button', { name: 'Пригласить' }));

    await screen.findByText('Приглашение отправлено');
    expect(api.find('POST', '/api/accounts/s1/invitations')[0].body).toEqual({ email: 'partner@example.com' });
    expect(await screen.findByText('приглашён partner@example.com')).toBeInTheDocument();
    expect(await screen.findByRole('button', { name: 'Отменить приглашение' })).toBeInTheDocument();
  });

  it('ошибка приглашения показывается у поля email', async () => {
    const shared = {
      ...accounts[0],
      id: 's1',
      name: 'Семья',
      kind: 'SHARED',
    };
    mockApi({
      'GET /api/accounts': { body: [...accounts, shared] },
      'GET /api/invitations': { body: [] },
      'POST /api/accounts/s1/invitations': problem(
        409,
        'INVITEE_NOT_REGISTERED',
        'Пользователь с таким email не зарегистрирован',
      ),
    });
    renderApp(<AccountsPage />);

    await userEvent.click(await screen.findByRole('button', { name: 'Пригласить на Семья' }));
    await userEvent.type(screen.getByLabelText('Email'), 'nobody@example.com');
    await userEvent.click(screen.getByRole('button', { name: 'Пригласить' }));

    expect(await screen.findByText('Пользователь с таким email не зарегистрирован')).toBeInTheDocument();
    expect(screen.getByLabelText('Email')).toHaveAttribute('aria-invalid', 'true');
  });

  it('отмена приглашения убирает кнопку отмены', async () => {
    const shared = {
      ...accounts[0],
      id: 's1',
      name: 'Семья',
      kind: 'SHARED',
      pendingInvitation: {
        id: 'inv1',
        inviteeEmail: 'partner@example.com',
        createdAt: '2026-09-01T00:00:00Z',
      },
    };
    let listed: unknown[] = [...accounts, shared];
    const api = mockApi({
      'GET /api/accounts': () => ({ body: listed }),
      'GET /api/invitations': { body: [] },
      'DELETE /api/accounts/s1/invitations/inv1': () => {
        listed = [...accounts, { ...shared, pendingInvitation: null }];
        return { status: 204 };
      },
    });
    renderApp(<AccountsPage />);

    await userEvent.click(await screen.findByRole('button', { name: 'Отменить приглашение' }));
    await screen.findByText('Приглашение отменено');
    expect(api.find('DELETE', '/api/accounts/s1/invitations/inv1')).toHaveLength(1);
    expect(await screen.findByRole('button', { name: 'Пригласить на Семья' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Отменить приглашение' })).not.toBeInTheDocument();
  });

  it('отклоняет входящее приглашение', async () => {
    const invitation = {
      id: 'inv1',
      accountId: 's1',
      accountName: 'Семья',
      inviterEmail: 'owner@example.com',
      inviteeEmail: 'me@example.com',
      createdAt: '2026-09-01T00:00:00Z',
    };
    let incoming = [invitation];
    const api = mockApi({
      'GET /api/accounts': { body: accounts },
      'GET /api/invitations': () => ({ body: incoming }),
      'POST /api/invitations/inv1/decline': () => {
        incoming = [];
        return { status: 204 };
      },
    });
    renderApp(<AccountsPage />);

    await userEvent.click(await screen.findByRole('button', { name: 'Отклонить' }));
    await screen.findByText('Приглашение отклонено');
    expect(api.find('POST', '/api/invitations/inv1/decline')).toHaveLength(1);
    expect(screen.queryByLabelText('Входящие приглашения')).not.toBeInTheDocument();
  });

  it('занятое имя при принятии показывает ошибку, счёт не появляется', async () => {
    const invitation = {
      id: 'inv1',
      accountId: 's1',
      accountName: 'Дом',
      inviterEmail: 'owner@example.com',
      inviteeEmail: 'me@example.com',
      createdAt: '2026-09-01T00:00:00Z',
    };
    mockApi({
      'GET /api/accounts': { body: accounts },
      'GET /api/invitations': { body: [invitation] },
      'POST /api/invitations/inv1/accept': problem(409, 'ACCOUNT_NAME_TAKEN', 'Счёт с таким названием уже существует'),
    });
    renderApp(<AccountsPage />);

    await userEvent.click(await screen.findByRole('button', { name: 'Принять' }));
    expect(await screen.findByText('Счёт с таким названием уже существует')).toBeInTheDocument();
    expect(screen.queryByText('Дом')).not.toBeInTheDocument();
    expect(screen.getByLabelText('Входящие приглашения')).toBeInTheDocument();
  });

  it('единственный владелец не видит кнопку выхода', async () => {
    const shared = {
      ...accounts[0],
      id: 's1',
      name: 'Семья',
      kind: 'SHARED',
      partnerEmail: null,
    };
    mockApi({
      'GET /api/accounts': { body: [...accounts, shared] },
      'GET /api/invitations': { body: [] },
    });
    renderApp(<AccountsPage />);

    expect(await screen.findByRole('button', { name: 'Пригласить на Семья' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Выйти из Семья' })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Удалить Семья' })).toBeInTheDocument();
  });

  it('индикатор приглашений в шапке ведёт на страницу счетов', async () => {
    localStorage.setItem('accessToken', 'jwt');
    mockApi({
      'GET /api/auth/me': { body: { id: 'u1', email: 'user@example.com' } },
      'GET /api/invitations': {
        body: [
          {
            id: 'inv1',
            accountId: 's1',
            accountName: 'Семья',
            inviterEmail: 'owner@example.com',
            inviteeEmail: 'user@example.com',
            createdAt: '2026-09-01T00:00:00Z',
          },
        ],
      },
      'GET /api/accounts': { body: accounts },
      'GET /api/categories': { body: [] },
      'GET /api/transactions': {
        body: { content: [], page: 0, size: 50, totalElements: 0, totalPages: 0 },
      },
    });
    renderApp(<App />, '/transactions');

    const invitations = await screen.findByRole('button', { name: 'Приглашения' });
    expect(screen.getByLabelText('Входящие приглашения')).toHaveTextContent('1');
    await userEvent.click(invitations);
    expect(screen.getByTestId('location')).toHaveTextContent('/accounts');
    expect(await screen.findByRole('heading', { name: 'Входящие приглашения' })).toBeInTheDocument();
  });
});

describe('UI-009: журнал общего счёта', () => {
  it('открытие журнала снимает счётчик непрочитанных', async () => {
    const shared = {
      ...accounts[0],
      id: 's1',
      name: 'Семья',
      kind: 'SHARED',
      unreadChangeCount: 2,
      partnerEmail: 'partner@example.com',
    };
    let unread = 2;
    const api = mockApi({
      'GET /api/accounts': () => ({ body: [{ ...shared, unreadChangeCount: unread }] }),
      'GET /api/invitations': { body: [] },
      'POST /api/accounts/s1/changes/read': () => {
        unread = 0;
        return { status: 204 };
      },
      'GET /api/accounts/s1/changes': {
        body: {
          content: [
            {
              id: 'c1',
              accountId: 's1',
              actorEmail: 'partner@example.com',
              createdAt: '2026-09-10T10:00:00Z',
              action: 'IMPORT_COMPLETED',
              summary: 'Импортирован файл statement.csv',
              importId: 'i1',
              affectedCount: 3,
            },
          ],
          page: 0,
          size: 50,
          totalElements: 1,
          totalPages: 1,
          unreadChangeCount: 0,
        },
      },
    });
    renderApp(<AccountsPage />);

    const row = (await screen.findByText('Семья')).closest('tr')!;
    expect(within(row).getAllByText('2').length).toBeGreaterThan(0);
    await userEvent.click(screen.getByRole('button', { name: 'Журнал Семья' }));
    expect(await screen.findByText('Импортирован файл statement.csv')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'История импортов' })).toHaveAttribute('href', '/import');
    expect(api.find('POST', '/api/accounts/s1/changes/read')).toHaveLength(1);
    await userEvent.click(screen.getByRole('button', { name: 'Закрыть' }));
    expect(within((await screen.findByText('Семья')).closest('tr')!).queryByText('2')).not.toBeInTheDocument();
  });
});
