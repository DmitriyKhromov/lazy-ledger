import { FormControl, InputLabel, MenuItem, Select } from '@mui/material';
import { useEffect } from 'react';
import { api, type Schemas } from '../api/client';
import { unwrap } from '../api/http';
import { useLoad } from '../hooks';

type Account = Schemas['Account'];

export function accountLabel(account: Account): string {
  return account.kind === 'SHARED' ? `${account.name} (общий)` : account.name;
}

/** Переключатель личного контура и общих счетов. Пустая строка означает личный контур. */
export default function ContourSwitcher({
  value,
  onChange,
}: {
  value: string;
  onChange: (accountId: string) => void;
}) {
  const accounts = useLoad(() => unwrap(api.GET('/accounts')), []);
  const shared = (accounts.data ?? []).filter((a) => a.kind === 'SHARED');
  useEffect(() => {
    if (!accounts.data || !value) return;
    if (!accounts.data.some((account) => account.kind === 'SHARED' && account.id === value)) onChange('');
  }, [accounts.data, onChange, value]);
  return (
    <FormControl size="small" sx={{ minWidth: 200 }}>
      <InputLabel id="contour-label" shrink>
        Контур
      </InputLabel>
      <Select
        labelId="contour-label"
        label="Контур"
        value={value}
        displayEmpty
        notched
        onChange={(e) => onChange(e.target.value)}
      >
        <MenuItem value="">Личные</MenuItem>
        {shared.map((account) => (
          <MenuItem key={account.id} value={account.id}>
            {account.name}
          </MenuItem>
        ))}
      </Select>
    </FormControl>
  );
}
