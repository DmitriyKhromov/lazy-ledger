import ChevronLeft from '@mui/icons-material/ChevronLeft';
import ChevronRight from '@mui/icons-material/ChevronRight';
import {
  Alert,
  Box,
  Button,
  Dialog,
  DialogActions,
  DialogContent,
  DialogContentText,
  DialogTitle,
  IconButton,
  LinearProgress,
  Stack,
  Typography,
} from '@mui/material';
import type { ReactNode } from 'react';
import type { LoadState } from '../hooks';
import { amountColor, formatMonth, formatMoney, shiftMonth } from '../format';

/** Сумма с цветом (расходы красным, доходы зелёным). */
export function Money({ value, colored = true }: { value: string | number; colored?: boolean }) {
  return (
    <Box component="span" sx={{ color: colored ? amountColor(value) : undefined, whiteSpace: 'nowrap' }}>
      {formatMoney(value)}
    </Box>
  );
}

/** Состояния загрузки и ошибки сетевой операции. */
export function LoadStatus({ state }: { state: Pick<LoadState<unknown>, 'loading' | 'error' | 'reload'> }) {
  return (
    <>
      {state.loading && <LinearProgress aria-label="Загрузка" sx={{ mb: 1 }} />}
      {state.error && (
        <Alert
          severity="error"
          sx={{ mb: 2 }}
          action={
            <Button color="inherit" size="small" onClick={state.reload}>
              Повторить
            </Button>
          }
        >
          {state.error}
        </Alert>
      )}
    </>
  );
}

export function PageHeader({ title, children }: { title: string; children?: ReactNode }) {
  return (
    <Stack direction="row" alignItems="center" justifyContent="space-between" sx={{ mb: 2 }}>
      <Typography variant="h5" component="h1">
        {title}
      </Typography>
      <Stack direction="row" spacing={1}>
        {children}
      </Stack>
    </Stack>
  );
}

interface ConfirmProps {
  open: boolean;
  title: string;
  text: ReactNode;
  confirmLabel?: string;
  busy?: boolean;
  onConfirm: () => void;
  onCancel: () => void;
}

export function ConfirmDialog({ open, title, text, confirmLabel = 'Удалить', busy, onConfirm, onCancel }: ConfirmProps) {
  return (
    <Dialog open={open} onClose={onCancel}>
      <DialogTitle>{title}</DialogTitle>
      <DialogContent>
        <DialogContentText>{text}</DialogContentText>
      </DialogContent>
      <DialogActions>
        <Button onClick={onCancel}>Отмена</Button>
        <Button color="error" variant="contained" onClick={onConfirm} disabled={busy}>
          {confirmLabel}
        </Button>
      </DialogActions>
    </Dialog>
  );
}

/** Выбор месяца стрелками. */
export function MonthSwitcher({ month, onChange }: { month: string; onChange: (month: string) => void }) {
  return (
    <Stack direction="row" alignItems="center" spacing={1}>
      <IconButton aria-label="Предыдущий месяц" onClick={() => onChange(shiftMonth(month, -1))}>
        <ChevronLeft />
      </IconButton>
      <Typography sx={{ minWidth: 160, textAlign: 'center', textTransform: 'capitalize' }} aria-live="polite">
        {formatMonth(month)}
      </Typography>
      <IconButton aria-label="Следующий месяц" onClick={() => onChange(shiftMonth(month, 1))}>
        <ChevronRight />
      </IconButton>
    </Stack>
  );
}