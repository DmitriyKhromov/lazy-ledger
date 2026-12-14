import { Alert, Box, Button, Link, Paper, Stack, TextField, Typography } from '@mui/material';
import { useState, type FormEvent } from 'react';
import { Link as RouterLink, useNavigate } from 'react-router-dom';
import { ApiError } from '../api/http';
import { useAuth } from '../auth/AuthContext';
import { ThemeToggle } from '../theme';

export default function LoginPage({ mode }: { mode: 'login' | 'register' }) {
  const { login, register } = useAuth();
  const navigate = useNavigate();
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [busy, setBusy] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const isLogin = mode === 'login';

  async function submit(event: FormEvent) {
    event.preventDefault();
    setBusy(true);
    setFormError(null);
    setFieldErrors({});
    try {
      if (isLogin) await login(email.trim(), password);
      else await register(email.trim(), password);
      navigate('/transactions', { replace: true });
    } catch (e) {
      if (e instanceof ApiError) {
        if (e.code === 'INVALID_CREDENTIALS') setFormError('Неверный email или пароль');
        else if (e.code === 'EMAIL_ALREADY_EXISTS') setFormError('Пользователь с таким email уже зарегистрирован');
        else if (e.fieldErrors.length > 0) {
          setFieldErrors(Object.fromEntries(e.fieldErrors.map((f) => [f.field, f.message])));
        } else setFormError(e.message);
      } else setFormError('Неизвестная ошибка');
    } finally {
      setBusy(false);
    }
  }

  return (
    <Box sx={{ display: 'flex', justifyContent: 'center', pt: 10 }}>
      <Box sx={{ position: 'fixed', top: 8, right: 8 }}>
        <ThemeToggle />
      </Box>
      <Paper sx={{ p: 4, width: 400 }}>
        <Stack component="form" spacing={2} onSubmit={submit} noValidate>
          <Typography variant="h5" component="h1">
            {isLogin ? 'Вход' : 'Регистрация'}
          </Typography>
          {formError && <Alert severity="error">{formError}</Alert>}
          <TextField
            label="Email"
            type="email"
            autoComplete="email"
            value={email}
            onChange={(e) => setEmail(e.target.value)}
            error={Boolean(fieldErrors.email)}
            helperText={fieldErrors.email}
            autoFocus
          />
          <TextField
            label="Пароль"
            type="password"
            autoComplete={isLogin ? 'current-password' : 'new-password'}
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            error={Boolean(fieldErrors.password)}
            helperText={fieldErrors.password}
          />
          <Button type="submit" variant="contained" disabled={busy}>
            {isLogin ? 'Войти' : 'Зарегистрироваться'}
          </Button>
          <Typography variant="body2">
            {isLogin ? (
              <>
                Нет аккаунта?{' '}
                <Link component={RouterLink} to="/register">
                  Зарегистрироваться
                </Link>
              </>
            ) : (
              <>
                Уже есть аккаунт?{' '}
                <Link component={RouterLink} to="/login">
                  Войти
                </Link>
              </>
            )}
          </Typography>
        </Stack>
      </Paper>
    </Box>
  );
}
