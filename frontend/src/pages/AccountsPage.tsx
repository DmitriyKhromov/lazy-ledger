import AddIcon from '@mui/icons-material/Add';
import DeleteIcon from '@mui/icons-material/Delete';
import EditIcon from '@mui/icons-material/Edit';
import { Button, IconButton, Paper, Table, TableBody, TableCell, TableHead, TableRow } from '@mui/material';
import { useState } from 'react';
import { api, type Schemas } from '../api/client';
import { errorMessage, unwrap } from '../api/http';
import { ConfirmDialog, LoadStatus, PageHeader } from '../components/common';
import NameDialog from '../components/NameDialog';
import { useNotify } from '../components/Notify';
import { useLoad } from '../hooks';

type Account = Schemas['Account'];

export default function AccountsPage() {
  const notify = useNotify();
  const accounts = useLoad(() => unwrap(api.GET('/accounts')), []);
  const [editing, setEditing] = useState<Account | 'new' | null>(null);
  const [deleting, setDeleting] = useState<Account | null>(null);
  const [busy, setBusy] = useState(false);

  async function save(name: string) {
    if (editing === 'new') {
      await unwrap(api.POST('/accounts', { body: { name } }));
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

  return (
    <>
      <PageHeader title="Счета">
        <Button variant="contained" startIcon={<AddIcon />} onClick={() => setEditing('new')}>
          Создать счёт
        </Button>
      </PageHeader>
      <LoadStatus state={accounts} />
      <Paper>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>Название</TableCell>
              <TableCell align="right">Операций</TableCell>
              <TableCell align="right" sx={{ width: 120 }}>
                Действия
              </TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {accounts.data?.map((account) => (
              <TableRow key={account.id} hover>
                <TableCell>{account.name}</TableCell>
                <TableCell align="right">{account.transactionCount}</TableCell>
                <TableCell align="right">
                  <IconButton aria-label={`Переименовать ${account.name}`} onClick={() => setEditing(account)}>
                    <EditIcon fontSize="small" />
                  </IconButton>
                  <IconButton aria-label={`Удалить ${account.name}`} onClick={() => setDeleting(account)}>
                    <DeleteIcon fontSize="small" />
                  </IconButton>
                </TableCell>
              </TableRow>
            ))}
            {accounts.data?.length === 0 && (
              <TableRow>
                <TableCell colSpan={3} align="center">
                  Счетов пока нет
                </TableCell>
              </TableRow>
            )}
          </TableBody>
        </Table>
      </Paper>
      <NameDialog
        open={editing !== null}
        title={editing === 'new' ? 'Новый счёт' : 'Переименовать счёт'}
        initialName={editing && editing !== 'new' ? editing.name : ''}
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
    </>
  );
}
