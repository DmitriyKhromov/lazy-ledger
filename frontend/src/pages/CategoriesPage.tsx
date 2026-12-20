import AddIcon from '@mui/icons-material/Add';
import DeleteIcon from '@mui/icons-material/Delete';
import EditIcon from '@mui/icons-material/Edit';
import {
  Button,
  FormControl,
  Grid2 as Grid,
  IconButton,
  InputLabel,
  List,
  ListItem,
  ListItemText,
  MenuItem,
  Paper,
  Select,
  Tab,
  Tabs,
  Typography,
} from '@mui/material';
import { useState } from 'react';
import { api, type Schemas } from '../api/client';
import { errorMessage, unwrap } from '../api/http';
import { ConfirmDialog, LoadStatus, PageHeader } from '../components/common';
import ContourSwitcher from '../components/ContourSwitcher';
import NameDialog from '../components/NameDialog';
import { useNotify } from '../components/Notify';
import { useLoad } from '../hooks';
import RulesTab from './RulesTab';

type Category = Schemas['Category'];
type CategoryType = Schemas['CategoryType'];

function CategoriesTab({ accountId }: { accountId: string }) {
  const notify = useNotify();
  const categories = useLoad(
    () => unwrap(api.GET('/categories', { params: { query: { accountId: accountId || undefined } } })),
    [accountId],
  );
  const [editing, setEditing] = useState<Category | 'new' | null>(null);
  const [newType, setNewType] = useState<CategoryType>('EXPENSE');
  const [deleting, setDeleting] = useState<Category | null>(null);
  const [busy, setBusy] = useState(false);

  async function save(name: string) {
    if (editing === 'new') {
      await unwrap(
        api.POST('/categories', {
          body: accountId ? { name, type: newType, accountId } : { name, type: newType },
        }),
      );
      notify('Категория создана', 'success');
    } else if (editing) {
      await unwrap(
        api.PATCH('/categories/{categoryId}', { params: { path: { categoryId: editing.id } }, body: { name } }),
      );
      notify('Категория переименована', 'success');
    }
    setEditing(null);
    categories.reload();
  }

  async function remove() {
    if (!deleting) return;
    setBusy(true);
    try {
      await unwrap(api.DELETE('/categories/{categoryId}', { params: { path: { categoryId: deleting.id } } }));
      notify('Категория удалена', 'success');
      setDeleting(null);
      categories.reload();
    } catch (e) {
      notify(errorMessage(e), 'error');
    } finally {
      setBusy(false);
    }
  }

  const section = (type: CategoryType, title: string) => (
    <Grid size={{ xs: 12, md: 6 }}>
      <Paper>
        <Typography variant="h6" sx={{ p: 2, pb: 0 }}>
          {title}
        </Typography>
        <List dense aria-label={title}>
          {categories.data
            ?.filter((c) => c.type === type)
            .map((c) => (
              <ListItem
                key={c.id}
                secondaryAction={
                  <>
                    <IconButton aria-label={`Переименовать ${c.name}`} onClick={() => setEditing(c)}>
                      <EditIcon fontSize="small" />
                    </IconButton>
                    <IconButton aria-label={`Удалить ${c.name}`} onClick={() => setDeleting(c)}>
                      <DeleteIcon fontSize="small" />
                    </IconButton>
                  </>
                }
              >
                <ListItemText primary={c.name} />
              </ListItem>
            ))}
          {categories.data?.filter((c) => c.type === type).length === 0 && (
            <ListItem>
              <ListItemText secondary="Пока нет категорий" />
            </ListItem>
          )}
        </List>
      </Paper>
    </Grid>
  );

  return (
    <>
      <PageHeader title="Категории">
        <Button
          variant="contained"
          startIcon={<AddIcon />}
          onClick={() => {
            setNewType('EXPENSE');
            setEditing('new');
          }}
        >
          Создать категорию
        </Button>
      </PageHeader>
      <LoadStatus state={categories} />
      <Grid container spacing={2}>
        {section('INCOME', 'Доходы')}
        {section('EXPENSE', 'Расходы')}
      </Grid>
      <NameDialog
        open={editing !== null}
        title={editing === 'new' ? 'Новая категория' : 'Переименовать категорию'}
        initialName={editing && editing !== 'new' ? editing.name : ''}
        extra={
          editing === 'new' ? (
            <FormControl fullWidth>
              <InputLabel id="category-type-label">Тип</InputLabel>
              <Select
                labelId="category-type-label"
                label="Тип"
                value={newType}
                onChange={(e) => setNewType(e.target.value as CategoryType)}
              >
                <MenuItem value="EXPENSE">Расход</MenuItem>
                <MenuItem value="INCOME">Доход</MenuItem>
              </Select>
            </FormControl>
          ) : undefined
        }
        onSubmit={save}
        onClose={() => setEditing(null)}
      />
      <ConfirmDialog
        open={deleting !== null}
        title="Удалить категорию?"
        text={`Категория «${deleting?.name ?? ''}» будет удалена вместе с правилами и бюджетами. Операции останутся без категории.`}
        busy={busy}
        onConfirm={remove}
        onCancel={() => setDeleting(null)}
      />
    </>
  );
}

export default function CategoriesPage() {
  const [tab, setTab] = useState(0);
  const [accountId, setAccountId] = useState('');
  return (
    <>
      <ContourSwitcher value={accountId} onChange={setAccountId} />
      <Tabs value={tab} onChange={(_, v: number) => setTab(v)} sx={{ mb: 2, mt: 2 }}>
        <Tab label="Категории" />
        <Tab label="Правила" />
      </Tabs>
      {tab === 0 ? <CategoriesTab accountId={accountId} /> : <RulesTab accountId={accountId} />}
    </>
  );
}
