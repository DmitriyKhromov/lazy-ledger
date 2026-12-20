import {
  Box,
  Button,
  Checkbox,
  Chip,
  FormControl,
  FormControlLabel,
  InputLabel,
  MenuItem,
  Paper,
  Select,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TablePagination,
  TableRow,
  TableSortLabel,
  TextField,
} from '@mui/material';
import {
  flexRender,
  getCoreRowModel,
  useReactTable,
  type ColumnDef,
  type SortingState,
} from '@tanstack/react-table';
import { useEffect, useMemo, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { api, type Schemas } from '../api/client';
import { errorMessage, unwrap } from '../api/http';
import { LoadStatus, Money, PageHeader } from '../components/common';
import { accountLabel } from '../components/ContourSwitcher';
import { useNotify } from '../components/Notify';
import { formatDate } from '../format';
import { useDebounced, useLoad } from '../hooks';
import SuggestionsDialog from './SuggestionsDialog';

type Transaction = Schemas['Transaction'];

const NO_CATEGORY = '';
const DEFAULT_SORTING: SortingState = [{ id: 'bookedOn', desc: true }];
const PAGE_SIZES = [50, 100, 200];

interface CategoryCellProps {
  transaction: Transaction;
  categories: Schemas['Category'][];
  onChange: (transaction: Transaction, categoryId: string | null) => void;
  onUnlink: (transaction: Transaction) => void;
}

function CategoryCell({ transaction, categories, onChange, onUnlink }: CategoryCellProps) {
  if (transaction.transferId) {
    return (
      <Stack direction="row" spacing={1} alignItems="center">
        <Chip size="small" label="Перевод" color="info" />
        <Button size="small" onClick={() => onUnlink(transaction)}>
          Снять отметку
        </Button>
      </Stack>
    );
  }
  const type = Number(transaction.amount) > 0 ? 'INCOME' : 'EXPENSE';
  return (
    <Select
      size="small"
      displayEmpty
      value={transaction.categoryId ?? NO_CATEGORY}
      onChange={(e) => onChange(transaction, e.target.value === NO_CATEGORY ? null : e.target.value)}
      inputProps={{ 'aria-label': `Категория: ${transaction.description}` }}
      sx={{ minWidth: 180 }}
    >
      <MenuItem value={NO_CATEGORY}>
        <em>Без категории</em>
      </MenuItem>
      {categories
        .filter((c) => c.type === type)
        .map((c) => (
          <MenuItem key={c.id} value={c.id}>
            {c.name}
          </MenuItem>
        ))}
    </Select>
  );
}

export default function TransactionsPage() {
  const notify = useNotify();
  const [params] = useSearchParams();

  const [accountId, setAccountId] = useState(params.get('accountId') ?? '');
  const [categoryId, setCategoryId] = useState(params.get('categoryId') ?? '');
  const [uncategorized, setUncategorized] = useState(params.get('uncategorized') === 'true');
  const [type, setType] = useState(params.get('type') ?? '');
  const [transfer, setTransfer] = useState(params.get('transfer') ?? '');
  const [from, setFrom] = useState(params.get('from') ?? '');
  const [to, setTo] = useState(params.get('to') ?? '');
  const [search, setSearch] = useState('');
  const query = useDebounced(search, 300);

  const [sorting, setSorting] = useState<SortingState>(DEFAULT_SORTING);
  const [pageIndex, setPageIndex] = useState(0);
  const [pageSize, setPageSize] = useState(50);
  const [selected, setSelected] = useState<Record<string, boolean>>({});
  const [bulkCategory, setBulkCategory] = useState('');
  const [suggestionsOpen, setSuggestionsOpen] = useState(false);
  const [rows, setRows] = useState<Transaction[]>([]);

  const accounts = useLoad(() => unwrap(api.GET('/accounts')), []);
  const categories = useLoad(async () => {
    const personal = await unwrap(api.GET('/categories'));
    const shared = (accounts.data ?? []).filter((a) => a.kind === 'SHARED');
    const extra = await Promise.all(
      shared.map((a) => unwrap(api.GET('/categories', { params: { query: { accountId: a.id } } }))),
    );
    return [...personal, ...extra.flat()];
  }, [accounts.data]);

  function categoriesFor(transaction: Transaction) {
    const account = accounts.data?.find((a) => a.id === transaction.accountId);
    return (categories.data ?? []).filter((c) =>
      account?.kind === 'SHARED' ? c.accountId === transaction.accountId : !c.accountId,
    );
  }

  const sort = `${sorting[0]?.id ?? 'bookedOn'},${sorting[0]?.desc === false ? 'asc' : 'desc'}`;
  const filterKey = [accountId, categoryId, uncategorized, type, transfer, from, to, query].join('|');

  // Смена фильтров возвращает на первую страницу и сбрасывает выбор строк.
  useEffect(() => {
    setPageIndex(0);
    setSelected({});
  }, [filterKey, sort, pageSize]);

  const page = useLoad(
    () =>
      unwrap(
        api.GET('/transactions', {
          params: {
            query: {
              accountId: accountId || undefined,
              categoryId: categoryId || undefined,
              uncategorized: uncategorized || undefined,
              type: (type || undefined) as Schemas['CategoryType'] | undefined,
              transfer: transfer === '' ? undefined : transfer === 'true',
              from: from || undefined,
              to: to || undefined,
              q: query.trim() || undefined,
              page: pageIndex,
              size: pageSize,
              sort,
            },
          },
        }),
      ),
    [filterKey, sort, pageIndex, pageSize],
  );

  useEffect(() => {
    if (page.data) setRows(page.data.content);
  }, [page.data]);

  async function changeCategory(transaction: Transaction, newCategoryId: string | null) {
    const previous = rows;
    const name = categories.data?.find((c) => c.id === newCategoryId)?.name ?? null;
    setRows((current) =>
      current.map((r) => (r.id === transaction.id ? { ...r, categoryId: newCategoryId, categoryName: name } : r)),
    );
    try {
      await unwrap(
        api.PATCH('/transactions/{transactionId}', {
          params: { path: { transactionId: transaction.id } },
          body: { categoryId: newCategoryId },
        }),
      );
    } catch (e) {
      setRows(previous);
      notify(errorMessage(e), 'error');
    }
  }

  async function unlink(transaction: Transaction) {
    try {
      await unwrap(
        api.DELETE('/transfers/{transferId}', { params: { path: { transferId: transaction.transferId! } } }),
      );
      notify('Отметка о переводе снята', 'success');
      page.reload();
    } catch (e) {
      notify(errorMessage(e), 'error');
    }
  }

  const selectedRows = rows.filter((r) => selected[r.id]);
  const hasIncome = selectedRows.some((r) => Number(r.amount) > 0);
  const hasExpense = selectedRows.some((r) => Number(r.amount) < 0);
  const hasTransfer = selectedRows.some((r) => r.transferId);
  const mixed = hasIncome && hasExpense;
  const bulkType = hasIncome ? 'INCOME' : 'EXPENSE';
  const selectedAccountIds = new Set(selectedRows.map((r) => r.accountId));
  const selectedAccounts = (accounts.data ?? []).filter((a) => selectedAccountIds.has(a.id));
  const mixedContour =
    selectedAccounts.some((a) => a.kind === 'SHARED') && selectedAccounts.some((a) => a.kind !== 'SHARED');
  const sharedSelected = selectedAccounts.some((a) => a.kind === 'SHARED');
  const bulkSource =
    selectedRows.length === 0
      ? []
      : categoriesFor(selectedRows[0]);
  const bulkOptions = bulkSource.filter((c) => c.type === bulkType);
  const canMarkTransfer =
    selectedRows.length === 2 && hasIncome && hasExpense && !hasTransfer && !sharedSelected && !mixedContour;

  async function bulkAssign() {
    try {
      const result = await unwrap(
        api.POST('/transactions/categorize', {
          body: { transactionIds: selectedRows.map((r) => r.id), categoryId: bulkCategory || null },
        }),
      );
      notify(`Обновлено операций: ${result.updated}`, 'success');
      setSelected({});
      page.reload();
    } catch (e) {
      notify(errorMessage(e), 'error');
    }
  }

  async function markTransfer() {
    const outgoing = selectedRows.find((r) => Number(r.amount) < 0)!;
    const incoming = selectedRows.find((r) => Number(r.amount) > 0)!;
    try {
      await unwrap(
        api.POST('/transfers', {
          body: { outgoingTransactionId: outgoing.id, incomingTransactionId: incoming.id },
        }),
      );
      notify('Операции отмечены как перевод', 'success');
      setSelected({});
      page.reload();
    } catch (e) {
      notify(errorMessage(e), 'error');
    }
  }

  const columns = useMemo<ColumnDef<Transaction>[]>(
    () => [
      {
        id: 'select',
        enableSorting: false,
        header: () => null,
        cell: ({ row }) => (
          <Checkbox
            size="small"
            checked={Boolean(selected[row.original.id])}
            onChange={(e) => setSelected((s) => ({ ...s, [row.original.id]: e.target.checked }))}
            inputProps={{ 'aria-label': `Выбрать: ${row.original.description}` }}
          />
        ),
      },
      {
        id: 'bookedOn',
        header: 'Дата',
        accessorFn: (r) => r.bookedOn,
        cell: ({ row }) => formatDate(row.original.bookedOn),
      },
      { id: 'account', header: 'Счёт', enableSorting: false, accessorFn: (r) => r.accountName },
      { id: 'description', header: 'Описание', accessorFn: (r) => r.description },
      {
        id: 'amount',
        header: 'Сумма',
        accessorFn: (r) => r.amount,
        cell: ({ row }) => <Money value={row.original.amount} />,
        meta: { align: 'right' },
      },
      {
        id: 'category',
        header: 'Категория',
        enableSorting: false,
        cell: ({ row }) => (
          <CategoryCell
            transaction={row.original}
            categories={categoriesFor(row.original)}
            onChange={changeCategory}
            onUnlink={unlink}
          />
        ),
      },
    ],
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [selected, categories.data, accounts.data, rows],
  );

  const table = useReactTable({
    data: rows,
    columns,
    getRowId: (r) => r.id,
    state: { sorting, pagination: { pageIndex, pageSize } },
    manualPagination: true,
    manualSorting: true,
    enableSortingRemoval: false,
    sortDescFirst: false,
    pageCount: page.data?.totalPages ?? -1,
    onSortingChange: setSorting,
    getCoreRowModel: getCoreRowModel(),
  });

  return (
    <>
      <PageHeader title="Операции">
        <Button variant="outlined" onClick={() => setSuggestionsOpen(true)}>
          Найти переводы
        </Button>
      </PageHeader>

      <Paper sx={{ p: 2, mb: 2 }}>
        <Stack direction="row" spacing={2} useFlexGap flexWrap="wrap" alignItems="center">
          <FormControl size="small" sx={{ minWidth: 160 }}>
            <InputLabel id="f-account">Счёт</InputLabel>
            <Select labelId="f-account" label="Счёт" value={accountId} onChange={(e) => setAccountId(e.target.value)}>
              <MenuItem value="">Все счета</MenuItem>
              {accounts.data?.map((a) => (
                <MenuItem key={a.id} value={a.id}>
                  {accountLabel(a)}
                </MenuItem>
              ))}
            </Select>
          </FormControl>
          <FormControl size="small" sx={{ minWidth: 160 }}>
            <InputLabel id="f-category">Категория</InputLabel>
            <Select
              labelId="f-category"
              label="Категория"
              value={categoryId}
              onChange={(e) => setCategoryId(e.target.value)}
            >
              <MenuItem value="">Все категории</MenuItem>
              {categories.data?.map((c) => (
                <MenuItem key={c.id} value={c.id}>
                  {c.name}
                </MenuItem>
              ))}
            </Select>
          </FormControl>
          <FormControl size="small" sx={{ minWidth: 130 }}>
            <InputLabel id="f-type">Тип</InputLabel>
            <Select labelId="f-type" label="Тип" value={type} onChange={(e) => setType(e.target.value)}>
              <MenuItem value="">Все</MenuItem>
              <MenuItem value="INCOME">Доходы</MenuItem>
              <MenuItem value="EXPENSE">Расходы</MenuItem>
            </Select>
          </FormControl>
          <FormControl size="small" sx={{ minWidth: 170 }}>
            <InputLabel id="f-transfer">Переводы</InputLabel>
            <Select
              labelId="f-transfer"
              label="Переводы"
              value={transfer}
              onChange={(e) => setTransfer(e.target.value)}
            >
              <MenuItem value="">Все операции</MenuItem>
              <MenuItem value="true">Только переводы</MenuItem>
              <MenuItem value="false">Без переводов</MenuItem>
            </Select>
          </FormControl>
          <TextField
            size="small"
            type="date"
            label="С"
            value={from}
            onChange={(e) => setFrom(e.target.value)}
            slotProps={{ inputLabel: { shrink: true } }}
          />
          <TextField
            size="small"
            type="date"
            label="По"
            value={to}
            onChange={(e) => setTo(e.target.value)}
            slotProps={{ inputLabel: { shrink: true } }}
          />
          <TextField
            size="small"
            label="Поиск по описанию"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
          />
          <FormControlLabel
            control={<Checkbox checked={uncategorized} onChange={(e) => setUncategorized(e.target.checked)} />}
            label="Без категории"
          />
        </Stack>
      </Paper>

      {selectedRows.length > 0 && (
        <Paper sx={{ p: 2, mb: 2 }} aria-label="Действия с выбранными">
          <Stack direction="row" spacing={2} alignItems="center" useFlexGap flexWrap="wrap">
            <Box>Выбрано: {selectedRows.length}</Box>
            <FormControl size="small" sx={{ minWidth: 200 }} disabled={mixed || hasTransfer}>
              <InputLabel id="bulk-category">Категория для выбранных</InputLabel>
              <Select
                labelId="bulk-category"
                label="Категория для выбранных"
                value={bulkCategory}
                onChange={(e) => setBulkCategory(e.target.value)}
              >
                <MenuItem value="">
                  <em>Без категории</em>
                </MenuItem>
                {bulkOptions.map((c) => (
                  <MenuItem key={c.id} value={c.id}>
                    {c.name}
                  </MenuItem>
                ))}
              </Select>
            </FormControl>
            <Button variant="contained" disabled={mixed || hasTransfer || mixedContour} onClick={bulkAssign}>
              Назначить категорию
            </Button>
            <Button variant="outlined" disabled={!canMarkTransfer} onClick={markTransfer}>
              Отметить как перевод
            </Button>
            {mixed && <Chip size="small" color="warning" label="Выбраны и доходы, и расходы" />}
          </Stack>
        </Paper>
      )}

      <LoadStatus state={page} />
      <Paper>
        <TableContainer>
          <Table size="small" aria-label="Операции">
            <TableHead>
              {table.getHeaderGroups().map((group) => (
                <TableRow key={group.id}>
                  {group.headers.map((header) => {
                    const align = (header.column.columnDef.meta as { align?: 'right' } | undefined)?.align;
                    const sorted = header.column.getIsSorted();
                    return (
                      <TableCell key={header.id} align={align} sortDirection={sorted || false}>
                        {header.column.getCanSort() ? (
                          <TableSortLabel
                            active={Boolean(sorted)}
                            direction={sorted || 'asc'}
                            onClick={header.column.getToggleSortingHandler()}
                          >
                            {flexRender(header.column.columnDef.header, header.getContext())}
                          </TableSortLabel>
                        ) : (
                          flexRender(header.column.columnDef.header, header.getContext())
                        )}
                      </TableCell>
                    );
                  })}
                </TableRow>
              ))}
            </TableHead>
            <TableBody>
              {table.getRowModel().rows.map((row) => (
                <TableRow key={row.id} hover selected={Boolean(selected[row.id])}>
                  {row.getVisibleCells().map((cell) => (
                    <TableCell
                      key={cell.id}
                      align={(cell.column.columnDef.meta as { align?: 'right' } | undefined)?.align}
                    >
                      {flexRender(cell.column.columnDef.cell, cell.getContext())}
                    </TableCell>
                  ))}
                </TableRow>
              ))}
              {page.data && rows.length === 0 && (
                <TableRow>
                  <TableCell colSpan={columns.length} align="center">
                    Операций не найдено
                  </TableCell>
                </TableRow>
              )}
            </TableBody>
          </Table>
        </TableContainer>
        <TablePagination
          component="div"
          count={page.data?.totalElements ?? 0}
          page={pageIndex}
          rowsPerPage={pageSize}
          rowsPerPageOptions={PAGE_SIZES}
          onPageChange={(_, p) => setPageIndex(p)}
          onRowsPerPageChange={(e) => setPageSize(Number(e.target.value))}
          labelRowsPerPage="Строк на странице"
          getItemAriaLabel={(type) =>
            ({ first: 'Первая страница', last: 'Последняя страница', next: 'Следующая страница', previous: 'Предыдущая страница' })[
              type
            ]
          }
          labelDisplayedRows={({ from: f, to: t, count }) => `${f}–${t} из ${count}`}
        />
      </Paper>

      <SuggestionsDialog
        open={suggestionsOpen}
        onClose={() => setSuggestionsOpen(false)}
        onChanged={() => page.reload()}
      />
    </>
  );
}
