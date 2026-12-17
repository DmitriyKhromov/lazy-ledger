import {
  Alert,
  Button,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableRow,
} from '@mui/material';
import { useEffect, useState } from 'react';
import { api, type Schemas } from '../api/client';
import { errorMessage, unwrap } from '../api/http';
import { LoadStatus, Money } from '../components/common';
import { useNotify } from '../components/Notify';
import { formatDate } from '../format';
import { useLoad } from '../hooks';

type Suggestion = Schemas['TransferSuggestion'];

interface Props {
  open: boolean;
  onClose: () => void;
  /** Вызывается после подтверждения перевода, чтобы обновить таблицу операций. */
  onChanged: () => void;
  /** Показать только пары, в которых есть операция этого импорта. */
  importId?: string;
}

/** Диалог предложений переводов (TRF-001): «Подтвердить» создаёт перевод для пары. */
export default function SuggestionsDialog({ open, onClose, onChanged, importId }: Props) {
  const notify = useNotify();
  const suggestions = useLoad(
    () =>
      open
        ? unwrap(api.GET('/transfers/suggestions', { params: { query: importId ? { importId } : {} } }))
        : Promise.resolve([] as Suggestion[]),
    [open, importId],
  );
  const [confirmed, setConfirmed] = useState<Set<string>>(new Set());
  const [busyId, setBusyId] = useState<string | null>(null);

  useEffect(() => {
    if (open) setConfirmed(new Set());
  }, [open]);

  async function confirm(suggestion: Suggestion) {
    setBusyId(suggestion.outgoing.id);
    try {
      await unwrap(
        api.POST('/transfers', {
          body: { outgoingTransactionId: suggestion.outgoing.id, incomingTransactionId: suggestion.incoming.id },
        }),
      );
      setConfirmed((s) => new Set(s).add(suggestion.outgoing.id));
      notify('Перевод подтверждён', 'success');
      onChanged();
    } catch (e) {
      notify(errorMessage(e), 'error');
    } finally {
      setBusyId(null);
    }
  }

  const items = (suggestions.data ?? []).filter((s) => !confirmed.has(s.outgoing.id));

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="md">
      <DialogTitle>Возможные переводы между счетами</DialogTitle>
      <DialogContent>
        <LoadStatus state={suggestions} />
        {!suggestions.loading && !suggestions.error && items.length === 0 && (
          <Alert severity="info">Предложений нет. Неоднозначные пары можно отметить вручную: выберите две операции.</Alert>
        )}
        {items.length > 0 && (
          <Table size="small" aria-label="Предложения переводов">
            <TableHead>
              <TableRow>
                <TableCell>Дата списания</TableCell>
                <TableCell>Откуда</TableCell>
                <TableCell>Дата зачисления</TableCell>
                <TableCell>Куда</TableCell>
                <TableCell align="right">Сумма</TableCell>
                <TableCell />
              </TableRow>
            </TableHead>
            <TableBody>
              {items.map((s) => (
                <TableRow key={s.outgoing.id}>
                  <TableCell>{formatDate(s.outgoing.bookedOn)}</TableCell>
                  <TableCell>
                    {s.outgoing.accountName}: {s.outgoing.description}
                  </TableCell>
                  <TableCell>{formatDate(s.incoming.bookedOn)}</TableCell>
                  <TableCell>
                    {s.incoming.accountName}: {s.incoming.description}
                  </TableCell>
                  <TableCell align="right">
                    <Money value={s.incoming.amount} colored={false} />
                  </TableCell>
                  <TableCell align="right">
                    <Button
                      size="small"
                      variant="contained"
                      disabled={busyId === s.outgoing.id}
                      onClick={() => confirm(s)}
                    >
                      Подтвердить
                    </Button>
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        )}
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>Закрыть</Button>
      </DialogActions>
    </Dialog>
  );
}
