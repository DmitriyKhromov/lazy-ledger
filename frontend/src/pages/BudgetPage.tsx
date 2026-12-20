import AddIcon from '@mui/icons-material/Add';
import DeleteIcon from '@mui/icons-material/Delete';
import {
  Box,
  Button,
  FormControl,
  IconButton,
  InputLabel,
  LinearProgress,
  MenuItem,
  Paper,
  Select,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableFooter,
  TableHead,
  TableRow,
  TextField,
  Typography,
} from '@mui/material';
import { useState } from 'react';
import { api, type Schemas } from '../api/client';
import { errorMessage, unwrap } from '../api/http';
import { LoadStatus, MonthSwitcher, Money, PageHeader } from '../components/common';
import ContourSwitcher from '../components/ContourSwitcher';
import { useNotify } from '../components/Notify';
import { formatPercent } from '../format';
import { useLoad } from '../hooks';
import { useMonthContour } from '../monthContour';

type BudgetItem = Schemas['BudgetItem'];

/** Ячейка суммы бюджета с редактированием по месту (Enter или потеря фокуса сохраняют). */
function AmountEditor({ item, onSave }: { item: BudgetItem; onSave: (amount: string) => Promise<void> }) {
  const [value, setValue] = useState(item.amount);
  const [error, setError] = useState<string | null>(null);

  async function commit() {
    const normalized = value.trim().replace(',', '.');
    if (normalized === item.amount) {
      setError(null);
      return;
    }
    try {
      await onSave(normalized);
      setError(null);
    } catch (e) {
      setError(errorMessage(e));
      setValue(item.amount);
    }
  }

  return (
    <TextField
      size="small"
      value={value}
      onChange={(e) => setValue(e.target.value)}
      onBlur={commit}
      onKeyDown={(e) => {
        if (e.key === 'Enter') (e.target as HTMLInputElement).blur();
      }}
      error={error !== null}
      helperText={error}
      slotProps={{ htmlInput: { 'aria-label': `Бюджет: ${item.categoryName}`, inputMode: 'decimal' } }}
      sx={{ width: 150 }}
    />
  );
}

export default function BudgetPage() {
  const notify = useNotify();
  const { month, accountId, setMonth, setAccountId } = useMonthContour();
  const budget = useLoad(
    () =>
      unwrap(
        api.GET('/budgets/{month}', {
          params: { path: { month }, query: { accountId: accountId || undefined } },
        }),
      ),
    [month, accountId],
  );
  const categories = useLoad(
    () =>
      unwrap(
        api.GET('/categories', { params: { query: { type: 'EXPENSE', accountId: accountId || undefined } } }),
      ),
    [accountId],
  );
  const [newCategory, setNewCategory] = useState('');
  const [newAmount, setNewAmount] = useState('');
  const [addError, setAddError] = useState<string | null>(null);

  const items = budget.data?.items ?? [];
  const available = (categories.data ?? []).filter((c) => !items.some((i) => i.categoryId === c.id));

  async function setAmount(categoryId: string, amount: string) {
    await unwrap(
      api.PUT('/budgets/{month}/{categoryId}', { params: { path: { month, categoryId } }, body: { amount } }),
    );
    budget.reload();
  }

  async function add() {
    setAddError(null);
    try {
      await setAmount(newCategory, newAmount.trim().replace(',', '.'));
      setNewCategory('');
      setNewAmount('');
    } catch (e) {
      setAddError(errorMessage(e));
    }
  }

  async function remove(item: BudgetItem) {
    try {
      await unwrap(
        api.DELETE('/budgets/{month}/{categoryId}', { params: { path: { month, categoryId: item.categoryId } } }),
      );
      notify('Бюджет удалён', 'success');
      budget.reload();
    } catch (e) {
      notify(errorMessage(e), 'error');
    }
  }

  return (
    <>
      <PageHeader title="Бюджет">
        <ContourSwitcher value={accountId} onChange={setAccountId} />
        <MonthSwitcher month={month} onChange={setMonth} />
      </PageHeader>
      <LoadStatus state={budget} />
      <Paper sx={{ mb: 3 }}>
        <Table size="small" aria-label="Бюджет по категориям">
          <TableHead>
            <TableRow>
              <TableCell>Категория</TableCell>
              <TableCell>Бюджет</TableCell>
              <TableCell align="right">Потрачено</TableCell>
              <TableCell align="right">Остаток</TableCell>
              <TableCell sx={{ width: 200 }}>Использовано</TableCell>
              <TableCell sx={{ width: 60 }} />
            </TableRow>
          </TableHead>
          <TableBody>
            {items.map((item) => (
              <TableRow
                key={item.categoryId}
                data-over-budget={item.overBudget}
                sx={item.overBudget ? { bgcolor: 'error.light', '& td': { color: 'error.contrastText' } } : undefined}
              >
                <TableCell>{item.categoryName}</TableCell>
                <TableCell>
                  <AmountEditor key={`${month}-${item.categoryId}-${item.amount}`} item={item} onSave={(a) => setAmount(item.categoryId, a)} />
                </TableCell>
                <TableCell align="right">
                  <Money value={item.spent} colored={false} />
                </TableCell>
                <TableCell align="right">
                  <Money value={item.remaining} colored={false} />
                </TableCell>
                <TableCell>
                  <Stack direction="row" spacing={1} alignItems="center">
                    <LinearProgress
                      variant="determinate"
                      value={Math.min(Number(item.usedPercent), 100)}
                      color={item.overBudget ? 'error' : 'primary'}
                      sx={{ flexGrow: 1, height: 8, borderRadius: 4 }}
                      aria-label={`Использовано ${item.categoryName}`}
                    />
                    <Typography variant="caption" sx={{ minWidth: 64, textAlign: 'right' }}>
                      {formatPercent(item.usedPercent)}
                    </Typography>
                  </Stack>
                </TableCell>
                <TableCell>
                  <IconButton aria-label={`Удалить бюджет ${item.categoryName}`} onClick={() => remove(item)}>
                    <DeleteIcon fontSize="small" />
                  </IconButton>
                </TableCell>
              </TableRow>
            ))}
            {budget.data && items.length === 0 && (
              <TableRow>
                <TableCell colSpan={6} align="center">
                  На этот месяц бюджет не задан
                </TableCell>
              </TableRow>
            )}
          </TableBody>
          {budget.data && (
            <TableFooter>
              <TableRow>
                <TableCell>
                  <strong>Итого</strong>
                </TableCell>
                <TableCell>
                  <Money value={budget.data.totals.budget} colored={false} />
                </TableCell>
                <TableCell align="right">
                  <Money value={budget.data.totals.spent} colored={false} />
                </TableCell>
                <TableCell align="right">
                  <Money value={budget.data.totals.remaining} colored={false} />
                </TableCell>
                <TableCell colSpan={2} />
              </TableRow>
            </TableFooter>
          )}
        </Table>
      </Paper>

      <Paper sx={{ p: 2 }}>
        <Typography variant="subtitle1" gutterBottom>
          Добавить бюджет
        </Typography>
        <Stack direction="row" spacing={2} alignItems="flex-start">
          <FormControl size="small" sx={{ minWidth: 220 }}>
            <InputLabel id="budget-category">Категория расходов</InputLabel>
            <Select
              labelId="budget-category"
              label="Категория расходов"
              value={newCategory}
              onChange={(e) => setNewCategory(e.target.value)}
            >
              {available.map((c) => (
                <MenuItem key={c.id} value={c.id}>
                  {c.name}
                </MenuItem>
              ))}
            </Select>
          </FormControl>
          <TextField
            size="small"
            label="Сумма, ₽"
            value={newAmount}
            onChange={(e) => setNewAmount(e.target.value)}
            error={addError !== null}
            helperText={addError}
            slotProps={{ htmlInput: { inputMode: 'decimal' } }}
          />
          <Box>
            <Button variant="contained" startIcon={<AddIcon />} disabled={!newCategory || !newAmount} onClick={add}>
              Добавить
            </Button>
          </Box>
        </Stack>
      </Paper>
    </>
  );
}
