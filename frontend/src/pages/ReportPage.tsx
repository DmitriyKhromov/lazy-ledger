import {
  Alert,
  Box,
  Card,
  CardContent,
  Chip,
  Grid2 as Grid,
  Link,
  Paper,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableRow,
  Typography,
  useTheme,
} from '@mui/material';
import { useState } from 'react';
import { Link as RouterLink } from 'react-router-dom';
import { Bar, BarChart, CartesianGrid, Cell, Legend, Pie, PieChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';
import { api, type Schemas } from '../api/client';
import { unwrap } from '../api/http';
import { LoadStatus, MonthSwitcher, Money, PageHeader } from '../components/common';
import ContourSwitcher from '../components/ContourSwitcher';
import { currentMonth, formatMoney, formatPercent, monthRange, plural } from '../format';
import { useLoad } from '../hooks';

type Breakdown = Schemas['CategoryBreakdownItem'];
type ExpenseBreakdown = Schemas['ExpenseBreakdownItem'];

/** Цвета элементов Recharts, согласованные с текущей темой. */
function useChartColors() {
  const theme = useTheme();
  return {
    text: theme.palette.text.secondary,
    grid: theme.palette.divider,
    tooltip: {
      contentStyle: { backgroundColor: theme.palette.background.paper, border: `1px solid ${theme.palette.divider}` },
      labelStyle: { color: theme.palette.text.primary },
      itemStyle: { color: theme.palette.text.primary },
    },
  };
}

const COLORS = ['#1976d2', '#388e3c', '#f57c00', '#7b1fa2', '#0097a7', '#c2185b', '#5d4037', '#455a64', '#afb42b'];

function SummaryCard({ title, value, colored }: { title: string; value: string; colored: boolean }) {
  return (
    <Card sx={{ flex: 1 }}>
      <CardContent>
        <Typography color="text.secondary" gutterBottom>
          {title}
        </Typography>
        <Typography variant="h5" component="div" data-testid={`summary-${title}`}>
          <Money value={value} colored={colored} />
        </Typography>
      </CardContent>
    </Card>
  );
}

function BreakdownBlock({
  title,
  items,
  withBudget,
}: {
  title: string;
  items: (Breakdown | ExpenseBreakdown)[];
  withBudget: boolean;
}) {
  const chart = useChartColors();
  if (items.length === 0) return null;
  const pieData = items.filter((i) => Number(i.amount) > 0).map((i) => ({ name: i.categoryName, value: Number(i.amount) }));
  return (
    <Paper sx={{ p: 2, mb: 3 }} component="section" aria-label={title}>
      <Typography variant="h6" gutterBottom>
        {title}
      </Typography>
      <Grid container spacing={2}>
        <Grid size={{ xs: 12, md: 5 }}>
          <Box sx={{ height: 280 }}>
            <ResponsiveContainer width="100%" height="100%">
              <PieChart>
                <Pie data={pieData} dataKey="value" nameKey="name" outerRadius={100} label={false}>
                  {pieData.map((_, i) => (
                    <Cell key={i} fill={COLORS[i % COLORS.length]} />
                  ))}
                </Pie>
                <Tooltip formatter={(v) => formatMoney(Number(v))} {...chart.tooltip} />
                <Legend />
              </PieChart>
            </ResponsiveContainer>
          </Box>
        </Grid>
        <Grid size={{ xs: 12, md: 7 }}>
          <Table size="small" aria-label={`Разбивка: ${title}`}>
            <TableHead>
              <TableRow>
                <TableCell>Категория</TableCell>
                <TableCell align="right">Сумма</TableCell>
                <TableCell align="right">Доля</TableCell>
                {withBudget && <TableCell align="right">Бюджет</TableCell>}
                {withBudget && <TableCell align="right">Остаток</TableCell>}
              </TableRow>
            </TableHead>
            <TableBody>
              {items.map((item) => {
                const expense = item as ExpenseBreakdown;
                const over = withBudget && expense.overBudget;
                return (
                  <TableRow
                    key={item.categoryId ?? 'none'}
                    data-over-budget={over ? 'true' : undefined}
                    sx={over ? { bgcolor: 'error.light', '& td': { color: 'error.contrastText' } } : undefined}
                  >
                    <TableCell>
                      {item.categoryName}
                      {over && <Chip size="small" color="error" label="Превышен" sx={{ ml: 1 }} />}
                    </TableCell>
                    <TableCell align="right">
                      <Money value={item.amount} colored={false} />
                    </TableCell>
                    <TableCell align="right">{formatPercent(item.sharePercent)}</TableCell>
                    {withBudget && (
                      <TableCell align="right">
                        {expense.budget != null ? <Money value={expense.budget} colored={false} /> : '—'}
                      </TableCell>
                    )}
                    {withBudget && (
                      <TableCell align="right">
                        {expense.remaining != null ? <Money value={expense.remaining} colored={false} /> : '—'}
                      </TableCell>
                    )}
                  </TableRow>
                );
              })}
            </TableBody>
          </Table>
        </Grid>
      </Grid>
    </Paper>
  );
}

function BudgetChart({ items }: { items: ExpenseBreakdown[] }) {
  const chart = useChartColors();
  const data = items
    .filter((i) => i.budget != null)
    .map((i) => ({ name: i.categoryName, fact: Number(i.amount), budget: Number(i.budget) }));
  if (data.length === 0) return null;
  return (
    <Paper sx={{ p: 2, mb: 3 }} component="section" aria-label="Факт и бюджет">
      <Typography variant="h6" gutterBottom>
        Факт и бюджет
      </Typography>
      <Box sx={{ height: 300 }}>
        <ResponsiveContainer width="100%" height="100%">
          <BarChart data={data}>
            <CartesianGrid strokeDasharray="3 3" stroke={chart.grid} />
            <XAxis dataKey="name" stroke={chart.text} />
            <YAxis stroke={chart.text} />
            <Tooltip formatter={(v) => formatMoney(Number(v))} cursor={{ fill: chart.grid }} {...chart.tooltip} />
            <Legend />
            <Bar dataKey="fact" name="Факт" fill="#d32f2f" />
            <Bar dataKey="budget" name="Бюджет" fill="#1976d2" />
          </BarChart>
        </ResponsiveContainer>
      </Box>
    </Paper>
  );
}

export default function ReportPage() {
  const [month, setMonth] = useState(currentMonth());
  const [accountId, setAccountId] = useState('');
  const report = useLoad(
    () => unwrap(api.GET('/reports/monthly', { params: { query: { month, accountId: accountId || undefined } } })),
    [month, accountId],
  );
  const data = report.data;
  const empty =
    data !== undefined &&
    Number(data.income) === 0 &&
    Number(data.expense) === 0 &&
    data.incomeByCategory.length === 0 &&
    data.expenseByCategory.every((i) => i.transactionCount === 0);
  const { from, to } = monthRange(month);

  return (
    <>
      <PageHeader title="Отчёт за месяц">
        <ContourSwitcher value={accountId} onChange={setAccountId} />
        <MonthSwitcher month={month} onChange={setMonth} />
      </PageHeader>
      <LoadStatus state={report} />
      {data && (
        <>
          {data.uncategorizedCount > 0 && (
            <Alert severity="warning" sx={{ mb: 2 }}>
              {data.uncategorizedCount} {plural(data.uncategorizedCount, ['операция', 'операции', 'операций'])} без
              категории.{' '}
              <Link component={RouterLink} to={`/transactions?uncategorized=true&from=${from}&to=${to}`}>
                Разнести
              </Link>
            </Alert>
          )}
          <Box sx={{ display: 'flex', gap: 2, mb: 3 }}>
            <SummaryCard title="Доходы" value={data.income} colored />
            <SummaryCard title="Расходы" value={Number(data.expense) === 0 ? data.expense : `-${data.expense}`} colored />
            <SummaryCard title="Итог" value={data.net} colored />
          </Box>
          {empty ? (
            <Alert severity="info">Нет операций за этот месяц</Alert>
          ) : (
            <>
              <BreakdownBlock title="Расходы по категориям" items={data.expenseByCategory} withBudget />
              <BudgetChart items={data.expenseByCategory} />
              <BreakdownBlock title="Доходы по категориям" items={data.incomeByCategory} withBudget={false} />
            </>
          )}
        </>
      )}
    </>
  );
}
