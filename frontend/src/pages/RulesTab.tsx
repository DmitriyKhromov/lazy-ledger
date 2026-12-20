import AddIcon from '@mui/icons-material/Add';
import ArrowDownward from '@mui/icons-material/ArrowDownward';
import ArrowUpward from '@mui/icons-material/ArrowUpward';
import DeleteIcon from '@mui/icons-material/Delete';
import EditIcon from '@mui/icons-material/Edit';
import {
  Alert,
  Button,
  FormControl,
  IconButton,
  InputLabel,
  MenuItem,
  Paper,
  Select,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableRow,
} from '@mui/material';
import { useState } from 'react';
import { api, type Schemas } from '../api/client';
import { ApiError, errorMessage, unwrap } from '../api/http';
import { ConfirmDialog, LoadStatus, PageHeader } from '../components/common';
import NameDialog from '../components/NameDialog';
import { useNotify } from '../components/Notify';
import { useLoad } from '../hooks';

type Rule = Schemas['Rule'];

export default function RulesTab({ accountId = '' }: { accountId?: string }) {
  const notify = useNotify();
  const rules = useLoad(
    () => unwrap(api.GET('/rules', { params: { query: { accountId: accountId || undefined } } })),
    [accountId],
  );
  const categories = useLoad(
    () => unwrap(api.GET('/categories', { params: { query: { accountId: accountId || undefined } } })),
    [accountId],
  );
  const [editing, setEditing] = useState<Rule | 'new' | null>(null);
  const [categoryId, setCategoryId] = useState('');
  const [deleting, setDeleting] = useState<Rule | null>(null);
  const [applyResult, setApplyResult] = useState<number | null>(null);
  const [busy, setBusy] = useState(false);

  const list = rules.data ?? [];

  function openEditor(rule: Rule | 'new') {
    setCategoryId(rule === 'new' ? '' : rule.categoryId);
    setEditing(rule);
  }

  async function save(pattern: string) {
    if (!categoryId) {
      throw new ApiError(0, 'VALIDATION_ERROR', 'Выберите категорию');
    }
    if (editing === 'new') {
      await unwrap(
        api.POST('/rules', { body: accountId ? { pattern, categoryId, accountId } : { pattern, categoryId } }),
      );
      notify('Правило создано', 'success');
    } else if (editing) {
      await unwrap(
        api.PATCH('/rules/{ruleId}', { params: { path: { ruleId: editing.id } }, body: { pattern, categoryId } }),
      );
      notify('Правило изменено', 'success');
    }
    setEditing(null);
    rules.reload();
  }

  async function move(index: number, delta: number) {
    const ids = list.map((r) => r.id);
    const target = index + delta;
    if (target < 0 || target >= ids.length) return;
    [ids[index], ids[target]] = [ids[target], ids[index]];
    try {
      await unwrap(api.PUT('/rules/order', { body: accountId ? { ruleIds: ids, accountId } : { ruleIds: ids } }));
      rules.reload();
    } catch (e) {
      notify(errorMessage(e), 'error');
    }
  }

  async function remove() {
    if (!deleting) return;
    setBusy(true);
    try {
      await unwrap(api.DELETE('/rules/{ruleId}', { params: { path: { ruleId: deleting.id } } }));
      notify('Правило удалено', 'success');
      setDeleting(null);
      rules.reload();
    } catch (e) {
      notify(errorMessage(e), 'error');
    } finally {
      setBusy(false);
    }
  }

  async function apply() {
    setBusy(true);
    try {
      const result = await unwrap(api.POST('/rules/apply', { body: accountId ? { accountId } : {} }));
      setApplyResult(result.categorized);
    } catch (e) {
      notify(errorMessage(e), 'error');
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <PageHeader title="Правила">
        <Button variant="outlined" onClick={apply} disabled={busy || list.length === 0}>
          Применить к неразнесённым операциям
        </Button>
        <Button variant="contained" startIcon={<AddIcon />} onClick={() => openEditor('new')}>
          Создать правило
        </Button>
      </PageHeader>
      {applyResult !== null && (
        <Alert severity="success" sx={{ mb: 2 }} onClose={() => setApplyResult(null)}>
          Разнесено операций: {applyResult}
        </Alert>
      )}
      <Alert severity="info" sx={{ mb: 2 }}>
        Правила проверяются сверху вниз, срабатывает первое подходящее. Совпадение по подстроке без учёта регистра.
      </Alert>
      <LoadStatus state={rules} />
      <Paper>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell sx={{ width: 50 }}>№</TableCell>
              <TableCell>Подстрока</TableCell>
              <TableCell>Категория</TableCell>
              <TableCell align="right" sx={{ width: 190 }}>
                Действия
              </TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {list.map((rule, index) => (
              <TableRow key={rule.id} hover>
                <TableCell>{index + 1}</TableCell>
                <TableCell>{rule.pattern}</TableCell>
                <TableCell>{rule.categoryName}</TableCell>
                <TableCell align="right">
                  <IconButton
                    aria-label={`Выше: ${rule.pattern}`}
                    disabled={index === 0}
                    onClick={() => move(index, -1)}
                  >
                    <ArrowUpward fontSize="small" />
                  </IconButton>
                  <IconButton
                    aria-label={`Ниже: ${rule.pattern}`}
                    disabled={index === list.length - 1}
                    onClick={() => move(index, 1)}
                  >
                    <ArrowDownward fontSize="small" />
                  </IconButton>
                  <IconButton aria-label={`Изменить ${rule.pattern}`} onClick={() => openEditor(rule)}>
                    <EditIcon fontSize="small" />
                  </IconButton>
                  <IconButton aria-label={`Удалить ${rule.pattern}`} onClick={() => setDeleting(rule)}>
                    <DeleteIcon fontSize="small" />
                  </IconButton>
                </TableCell>
              </TableRow>
            ))}
            {rules.data && list.length === 0 && (
              <TableRow>
                <TableCell colSpan={4} align="center">
                  Правил пока нет
                </TableCell>
              </TableRow>
            )}
          </TableBody>
        </Table>
      </Paper>
      <NameDialog
        open={editing !== null}
        title={editing === 'new' ? 'Новое правило' : 'Изменить правило'}
        label="Подстрока в описании"
        initialName={editing && editing !== 'new' ? editing.pattern : ''}
        extra={
          <FormControl fullWidth>
            <InputLabel id="rule-category-label">Категория</InputLabel>
            <Select
              labelId="rule-category-label"
              label="Категория"
              value={categoryId}
              onChange={(e) => setCategoryId(e.target.value)}
            >
              {categories.data?.map((c) => (
                <MenuItem key={c.id} value={c.id}>
                  {c.name} ({c.type === 'INCOME' ? 'доход' : 'расход'})
                </MenuItem>
              ))}
            </Select>
          </FormControl>
        }
        onSubmit={save}
        onClose={() => setEditing(null)}
      />
      <ConfirmDialog
        open={deleting !== null}
        title="Удалить правило?"
        text={`Правило «${deleting?.pattern ?? ''}» будет удалено. Уже разнесённые операции не изменятся.`}
        busy={busy}
        onConfirm={remove}
        onCancel={() => setDeleting(null)}
      />
    </>
  );
}
