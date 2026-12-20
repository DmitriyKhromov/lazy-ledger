import AddIcon from '@mui/icons-material/Add';
import DeleteIcon from '@mui/icons-material/Delete';
import EditIcon from '@mui/icons-material/Edit';
import HistoryIcon from '@mui/icons-material/History';
import LogoutIcon from '@mui/icons-material/Logout';
import PersonAddIcon from '@mui/icons-material/PersonAdd';
import {
  Badge,
  Button,
  Chip,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  IconButton,
  Link,
  Paper,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableRow,
  TextField,
  Typography,
} from '@mui/material';
import { useState } from 'react';
import { Link as RouterLink } from 'react-router-dom';
import { api, type Schemas } from '../api/client';
import { errorMessage, unwrap } from '../api/http';
import { ConfirmDialog, LoadStatus, PageHeader } from '../components/common';
import NameDialog from '../components/NameDialog';
import { useNotify } from '../components/Notify';
import { formatDateTime } from '../format';
import { useLoad } from '../hooks';

type Account = Schemas['Account'];
type Invitation = Schemas['Invitation'];
type ChangeLogEntry = Schemas['ChangeLogEntry'];

export default function AccountsPage() {
  const notify = useNotify();
  const accounts = useLoad(() => unwrap(api.GET('/accounts')), []);
  const invitations = useLoad(() => unwrap(api.GET('/invitations')), []);
  const [editing, setEditing] = useState<Account | 'new-personal' | 'new-shared' | null>(null);
  const [deleting, setDeleting] = useState<Account | null>(null);
  const [leaving, setLeaving] = useState<Account | null>(null);
  const [inviting, setInviting] = useState<Account | null>(null);
  const [inviteEmail, setInviteEmail] = useState('');
  const [inviteError, setInviteError] = useState<string | null>(null);
  const [logAccount, setLogAccount] = useState<Account | null>(null);
  const [busy, setBusy] = useState(false);

  async function save(name: string) {
    if (editing === 'new-personal' || editing === 'new-shared') {
      await unwrap(
        api.POST('/accounts', { body: { name, kind: editing === 'new-shared' ? 'SHARED' : 'PERSONAL' } }),
      );
      notify('Счёт создан', 'success');
    } else if (editing) {
      await unwrap(
        api.PATCH('/accounts/{accountId}', { params: { path: { accountId: editing.id } }, body: { name } }),
      );
      notify('Счёт переименован', 'success');
    }
    setEditing(null);
    accounts.reload();
  }

  async function remove() {
    if (!deleting) return;
    setBusy(true);
    try {
      await unwrap(api.DELETE('/accounts/{accountId}', { params: { path: { accountId: deleting.id } } }));
      notify('Счёт удалён', 'success');
      setDeleting(null);
      accounts.reload();
    } catch (e) {
      notify(errorMessage(e), 'error');
    } finally {
      setBusy(false);
    }
  }

  async function leave() {
    if (!leaving) return;
    setBusy(true);
    try {
      await unwrap(api.POST('/accounts/{accountId}/leave', { params: { path: { accountId: leaving.id } } }));
      notify('Вы вышли из общего счёта', 'success');
      setLeaving(null);
      accounts.reload();
    } catch (e) {
      notify(errorMessage(e), 'error');
    } finally {
      setBusy(false);
    }
  }

  async function sendInvite() {
    if (!inviting) return;
    setInviteError(null);
    try {
      await unwrap(
        api.POST('/accounts/{accountId}/invitations', {
          params: { path: { accountId: inviting.id } },
          body: { email: inviteEmail },
        }),
      );
      notify('Приглашение отправлено', 'success');
      setInviting(null);
      setInviteEmail('');
      accounts.reload();
    } catch (e) {
      setInviteError(errorMessage(e));
    }
  }

  async function cancelInvite(account: Account) {
    if (!account.pendingInvitation) return;
    try {
      await unwrap(
        api.DELETE('/accounts/{accountId}/invitations/{invitationId}', {
          params: { path: { accountId: account.id, invitationId: account.pendingInvitation.id } },
        }),
      );
      notify('Приглашение отменено', 'success');
      accounts.reload();
    } catch (e) {
      notify(errorMessage(e), 'error');
    }
  }

  async function accept(invitation: Invitation) {
    try {
      await unwrap(
        api.POST('/invitations/{invitationId}/accept', { params: { path: { invitationId: invitation.id } } }),
      );
      notify('Приглашение принято', 'success');
      invitations.reload();
      accounts.reload();
    } catch (e) {
      notify(errorMessage(e), 'error');
    }
  }

  async function decline(invitation: Invitation) {
    try {
      await unwrap(
        api.POST('/invitations/{invitationId}/decline', { params: { path: { invitationId: invitation.id } } }),
      );
      notify('Приглашение отклонено', 'success');
      invitations.reload();
    } catch (e) {
      notify(errorMessage(e), 'error');
    }
  }

  async function openLog(account: Account) {
    setLogAccount(account);
    try {
      await unwrap(
        api.POST('/accounts/{accountId}/changes/read', { params: { path: { accountId: account.id } } }),
      );
      accounts.reload();
    } catch (e) {
      notify(errorMessage(e), 'error');
    }
  }

  return (
    <>
      <PageHeader title="Счета">
        <Button variant="outlined" startIcon={<AddIcon />} onClick={() => setEditing('new-shared')}>
          Создать общий счёт
        </Button>
        <Button variant="contained" startIcon={<AddIcon />} onClick={() => setEditing('new-personal')}>
          Создать счёт
        </Button>
      </PageHeader>

      {(invitations.data?.length ?? 0) > 0 && (
        <Paper sx={{ p: 2, mb: 2 }} aria-label="Входящие приглашения">
          <Typography variant="h6" gutterBottom>
            Входящие приглашения
          </Typography>
          {invitations.data?.map((invitation) => (
            <Stack key={invitation.id} direction="row" spacing={2} alignItems="center" sx={{ mb: 1 }}>
              <Typography>
                {invitation.accountName} от {invitation.inviterEmail}
              </Typography>
              <Button size="small" variant="contained" onClick={() => accept(invitation)}>
                Принять
              </Button>
              <Button size="small" onClick={() => decline(invitation)}>
                Отклонить
              </Button>
            </Stack>
          ))}
        </Paper>
      )}

      <LoadStatus state={accounts} />
      <Paper>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>Название</TableCell>
              <TableCell>Тип</TableCell>
              <TableCell>Владельцы</TableCell>
              <TableCell align="right">Операций</TableCell>
              <TableCell align="right" sx={{ width: 220 }}>
                Действия
              </TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {accounts.data?.map((account) => (
              <TableRow key={account.id} hover>
                <TableCell>
                  <Stack direction="row" spacing={1} alignItems="center">
                    <span>{account.name}</span>
                    {account.kind === 'SHARED' && account.unreadChangeCount > 0 && (
                      <Chip size="small" color="warning" label={account.unreadChangeCount} />
                    )}
                  </Stack>
                </TableCell>
                <TableCell>{account.kind === 'SHARED' ? 'Общий' : 'Личный'}</TableCell>
                <TableCell>
                  {account.kind === 'SHARED'
                    ? account.partnerEmail ?? (account.pendingInvitation
                      ? `приглашён ${account.pendingInvitation.inviteeEmail}`
                      : '—')
                    : '—'}
                </TableCell>
                <TableCell align="right">{account.transactionCount}</TableCell>
                <TableCell align="right">
                  <IconButton aria-label={`Переименовать ${account.name}`} onClick={() => setEditing(account)}>
                    <EditIcon fontSize="small" />
                  </IconButton>
                  {account.kind === 'SHARED' && (
                    <>
                      <IconButton aria-label={`Журнал ${account.name}`} onClick={() => openLog(account)}>
                        <Badge badgeContent={account.unreadChangeCount} color="warning">
                          <HistoryIcon fontSize="small" />
                        </Badge>
                      </IconButton>
                      {!account.partnerEmail && !account.pendingInvitation && (
                        <IconButton aria-label={`Пригласить на ${account.name}`} onClick={() => setInviting(account)}>
                          <PersonAddIcon fontSize="small" />
                        </IconButton>
                      )}
                      {account.pendingInvitation && (
                        <Button size="small" onClick={() => cancelInvite(account)}>
                          Отменить приглашение
                        </Button>
                      )}
                      {account.partnerEmail && (
                        <IconButton aria-label={`Выйти из ${account.name}`} onClick={() => setLeaving(account)}>
                          <LogoutIcon fontSize="small" />
                        </IconButton>
                      )}
                    </>
                  )}
                  <IconButton aria-label={`Удалить ${account.name}`} onClick={() => setDeleting(account)}>
                    <DeleteIcon fontSize="small" />
                  </IconButton>
                </TableCell>
              </TableRow>
            ))}
            {accounts.data?.length === 0 && (
              <TableRow>
                <TableCell colSpan={5} align="center">
                  Счетов пока нет
                </TableCell>
              </TableRow>
            )}
          </TableBody>
        </Table>
      </Paper>
      <NameDialog
        open={editing !== null}
        title={
          editing === 'new-personal' ? 'Новый счёт' : editing === 'new-shared' ? 'Новый общий счёт' : 'Переименовать счёт'
        }
        initialName={editing && editing !== 'new-personal' && editing !== 'new-shared' ? editing.name : ''}
        onSubmit={save}
        onClose={() => setEditing(null)}
      />
      <ConfirmDialog
        open={deleting !== null}
        title="Удалить счёт?"
        text={`Вместе со счётом «${deleting?.name ?? ''}» будут удалены все его операции (${
          deleting?.transactionCount ?? 0
        }). Это действие необратимо.`}
        busy={busy}
        onConfirm={remove}
        onCancel={() => setDeleting(null)}
      />
      <ConfirmDialog
        open={leaving !== null}
        title="Выйти из общего счёта?"
        text={`Счёт «${leaving?.name ?? ''}» останется у второго владельца. Вы больше не увидите его операции и журнал.`}
        confirmLabel="Выйти"
        busy={busy}
        onConfirm={leave}
        onCancel={() => setLeaving(null)}
      />
      <Dialog open={inviting !== null} onClose={() => setInviting(null)}>
        <DialogTitle>Пригласить владельца</DialogTitle>
        <DialogContent>
          <TextField
            autoFocus
            margin="dense"
            label="Email"
            fullWidth
            value={inviteEmail}
            onChange={(e) => setInviteEmail(e.target.value)}
            error={inviteError !== null}
            helperText={inviteError}
          />
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setInviting(null)}>Отмена</Button>
          <Button variant="contained" onClick={sendInvite}>
            Пригласить
          </Button>
        </DialogActions>
      </Dialog>
      <ChangeLogDialog account={logAccount} onClose={() => setLogAccount(null)} />
    </>
  );
}

function ChangeLogDialog({ account, onClose }: { account: Account | null; onClose: () => void }) {
  const changes = useLoad(
    () =>
      account
        ? unwrap(
            api.GET('/accounts/{accountId}/changes', {
              params: { path: { accountId: account.id }, query: { size: 50 } },
            }),
          )
        : Promise.resolve({ content: [] as ChangeLogEntry[], unreadChangeCount: 0 }),
    [account?.id],
  );
  return (
    <Dialog open={account !== null} onClose={onClose} fullWidth maxWidth="sm">
      <DialogTitle>Журнал: {account?.name}</DialogTitle>
      <DialogContent>
        <LoadStatus state={changes} />
        {(changes.data?.content ?? []).map((entry) => (
          <Stack key={entry.id} sx={{ mb: 1.5 }}>
            <Typography variant="body2" color="text.secondary">
              {formatDateTime(entry.createdAt)} · {entry.actorEmail}
            </Typography>
            <Typography>{entry.summary}</Typography>
            {entry.action === 'IMPORT_COMPLETED' && (
              <Link component={RouterLink} to="/import">
                История импортов
              </Link>
            )}
          </Stack>
        ))}
        {changes.data && changes.data.content.length === 0 && (
          <Typography color="text.secondary">Записей пока нет</Typography>
        )}
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>Закрыть</Button>
      </DialogActions>
    </Dialog>
  );
}
