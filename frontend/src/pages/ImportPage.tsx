import UploadFile from '@mui/icons-material/UploadFile';
import {
  Alert,
  AlertTitle,
  Box,
  Button,
  Card,
  CardContent,
  FormControl,
  InputLabel,
  Link,
  MenuItem,
  Paper,
  Select,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableRow,
  Typography,
} from '@mui/material';
import { useRef, useState } from 'react';
import { Link as RouterLink } from 'react-router-dom';
import { api, uploadImport, type Schemas } from '../api/client';
import { ApiError, unwrap } from '../api/http';
import { LoadStatus, PageHeader } from '../components/common';
import { formatDate, formatDateTime } from '../format';
import { useLoad } from '../hooks';

type ImportReport = Schemas['Import'];

function ReportCard({ report }: { report: ImportReport }) {
  const rows: [string, string | number][] = [
    ['Период', `${formatDate(report.periodFrom)} – ${formatDate(report.periodTo)}`],
    ['Строк в файле', report.totalRows],
    ['Добавлено', report.imported],
    ['Пропущено как дубли', report.skippedDuplicates],
    ['Разнесено по правилам', report.categorizedByRules],
    ['Не найдено в файле', report.unmatchedExisting],
  ];
  return (
    <Card sx={{ mb: 3 }} aria-label="Отчёт об импорте">
      <CardContent>
        <Typography variant="h6" gutterBottom>
          Импорт выполнен: {report.fileName}
        </Typography>
        <Table size="small">
          <TableBody>
            {rows.map(([label, value]) => (
              <TableRow key={label}>
                <TableCell>{label}</TableCell>
                <TableCell align="right">{value}</TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
        <Box sx={{ mt: 2 }}>
          <Link component={RouterLink} to={`/transactions?accountId=${report.accountId}`}>
            Перейти к операциям счёта
          </Link>
        </Box>
      </CardContent>
    </Card>
  );
}

function ErrorsTable({ problem }: { problem: Partial<Schemas['ImportProblem']> }) {
  const errors = problem.importErrors ?? [];
  const total = problem.totalErrors ?? errors.length;
  return (
    <Alert severity="error" sx={{ mb: 3 }}>
      <AlertTitle>
        Файл не прошёл проверку, ничего не импортировано. Ошибок: {total}
      </AlertTitle>
      <Table size="small" aria-label="Ошибки файла">
        <TableHead>
          <TableRow>
            <TableCell>Строка</TableCell>
            <TableCell>Код</TableCell>
            <TableCell>Сообщение</TableCell>
          </TableRow>
        </TableHead>
        <TableBody>
          {errors.map((e, i) => (
            <TableRow key={`${e.line}-${i}`}>
              <TableCell>{e.line}</TableCell>
              <TableCell>{e.code}</TableCell>
              <TableCell>{e.message}</TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
      {total > errors.length && (
        <Typography variant="body2" sx={{ mt: 1 }}>
          Показаны первые {errors.length} из {total} ошибок.
        </Typography>
      )}
    </Alert>
  );
}

export default function ImportPage() {
  const accounts = useLoad(() => unwrap(api.GET('/accounts')), []);
  const history = useLoad(() => unwrap(api.GET('/imports')), []);
  const [accountId, setAccountId] = useState('');
  const [file, setFile] = useState<File | null>(null);
  const [busy, setBusy] = useState(false);
  const [report, setReport] = useState<ImportReport | null>(null);
  const [problem, setProblem] = useState<Partial<Schemas['ImportProblem']> | null>(null);
  const [error, setError] = useState<string | null>(null);
  const fileInput = useRef<HTMLInputElement>(null);

  async function submit() {
    if (!accountId || !file) return;
    setBusy(true);
    setReport(null);
    setProblem(null);
    setError(null);
    try {
      const result = await unwrap(uploadImport(accountId, file));
      setReport(result);
      setFile(null);
      if (fileInput.current) fileInput.current.value = '';
      history.reload();
    } catch (e) {
      if (e instanceof ApiError && e.code === 'IMPORT_VALIDATION_FAILED') setProblem(e.problem ?? {});
      else setError(e instanceof Error ? e.message : 'Неизвестная ошибка');
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <PageHeader title="Импорт выписки" />
      <Paper sx={{ p: 2, mb: 3 }}>
        <Stack direction={{ xs: 'column', md: 'row' }} spacing={2} alignItems={{ md: 'center' }}>
          <FormControl sx={{ minWidth: 240 }}>
            <InputLabel id="import-account-label">Счёт</InputLabel>
            <Select
              labelId="import-account-label"
              label="Счёт"
              value={accountId}
              onChange={(e) => setAccountId(e.target.value)}
            >
              {accounts.data?.map((a) => (
                <MenuItem key={a.id} value={a.id}>
                  {a.name}
                </MenuItem>
              ))}
            </Select>
          </FormControl>
          <Button component="label" variant="outlined" startIcon={<UploadFile />}>
            {file ? file.name : 'Выбрать файл .csv'}
            <input
              ref={fileInput}
              hidden
              type="file"
              accept=".csv,text/csv"
              aria-label="Файл выписки"
              onChange={(e) => setFile(e.target.files?.[0] ?? null)}
            />
          </Button>
          <Button variant="contained" disabled={!accountId || !file || busy} onClick={submit}>
            Загрузить
          </Button>
        </Stack>
        <Typography variant="body2" color="text.secondary" sx={{ mt: 2 }}>
          Формат: UTF-8, первая строка <code>date;amount;description</code>, например <code>2026-09-10;-180.00;Кофе</code>.
          Один файл относится к одному счёту; выписка должна содержать все операции за свой период.
        </Typography>
      </Paper>
      <LoadStatus state={accounts} />
      {error && (
        <Alert severity="error" sx={{ mb: 3 }}>
          {error}
        </Alert>
      )}
      {problem && <ErrorsTable problem={problem} />}
      {report && <ReportCard report={report} />}

      <Typography variant="h6" gutterBottom>
        История импортов
      </Typography>
      <LoadStatus state={history} />
      <Paper>
        <Table size="small" aria-label="История импортов">
          <TableHead>
            <TableRow>
              <TableCell>Дата</TableCell>
              <TableCell>Файл</TableCell>
              <TableCell>Счёт</TableCell>
              <TableCell>Период</TableCell>
              <TableCell align="right">Строк</TableCell>
              <TableCell align="right">Добавлено</TableCell>
              <TableCell align="right">Дубли</TableCell>
              <TableCell align="right">По правилам</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {history.data?.map((i) => (
              <TableRow key={i.id} hover>
                <TableCell>{formatDateTime(i.createdAt)}</TableCell>
                <TableCell>{i.fileName}</TableCell>
                <TableCell>{i.accountName}</TableCell>
                <TableCell>
                  {formatDate(i.periodFrom)} – {formatDate(i.periodTo)}
                </TableCell>
                <TableCell align="right">{i.totalRows}</TableCell>
                <TableCell align="right">{i.imported}</TableCell>
                <TableCell align="right">{i.skippedDuplicates}</TableCell>
                <TableCell align="right">{i.categorizedByRules}</TableCell>
              </TableRow>
            ))}
            {history.data?.length === 0 && (
              <TableRow>
                <TableCell colSpan={8} align="center">
                  Импортов пока не было
                </TableCell>
              </TableRow>
            )}
          </TableBody>
        </Table>
      </Paper>
    </>
  );
}
