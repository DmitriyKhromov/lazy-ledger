import { Alert, Button, Dialog, DialogActions, DialogContent, DialogTitle, Stack, TextField } from '@mui/material';
import { useEffect, useState, type FormEvent, type ReactNode } from 'react';
import { ApiError } from '../api/http';

interface Props {
  open: boolean;
  title: string;
  label?: string;
  initialName?: string;
  submitLabel?: string;
  /** Дополнительные поля формы (например, тип категории). */
  extra?: ReactNode;
  onSubmit: (name: string) => Promise<void>;
  onClose: () => void;
}

/** Диалог ввода названия; ошибки валидации и конфликт имени показываются у поля. */
export default function NameDialog({
  open,
  title,
  label = 'Название',
  initialName = '',
  submitLabel = 'Сохранить',
  extra,
  onSubmit,
  onClose,
}: Props) {
  const [name, setName] = useState(initialName);
  const [fieldError, setFieldError] = useState<string | null>(null);
  const [generalError, setGeneralError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    if (open) {
      setName(initialName);
      setFieldError(null);
      setGeneralError(null);
    }
  }, [open, initialName]);

  async function submit(event: FormEvent) {
    event.preventDefault();
    setBusy(true);
    setFieldError(null);
    setGeneralError(null);
    try {
      await onSubmit(name.trim());
    } catch (e) {
      if (e instanceof ApiError) {
        const field = e.fieldMessage('name') ?? (e.code.endsWith('NAME_TAKEN') ? e.message : null);
        if (field) setFieldError(field);
        else setGeneralError(e.message);
      } else setGeneralError('Неизвестная ошибка');
    } finally {
      setBusy(false);
    }
  }

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="xs">
      <form onSubmit={submit} noValidate>
        <DialogTitle>{title}</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ pt: 1 }}>
            {generalError && <Alert severity="error">{generalError}</Alert>}
            <TextField
              label={label}
              value={name}
              onChange={(e) => setName(e.target.value)}
              error={fieldError !== null}
              helperText={fieldError}
              autoFocus
              fullWidth
            />
            {extra}
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={onClose}>Отмена</Button>
          <Button type="submit" variant="contained" disabled={busy}>
            {submitLabel}
          </Button>
        </DialogActions>
      </form>
    </Dialog>
  );
}
