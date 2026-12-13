import { Alert, Box, Chip, Container, Stack, Typography } from '@mui/material';
import { useEffect, useState } from 'react';

type BackendStatus = 'checking' | 'up' | 'down';

export default function App() {
  const [status, setStatus] = useState<BackendStatus>('checking');

  useEffect(() => {
    fetch('/api/actuator/health')
      .then((r) => setStatus(r.ok ? 'up' : 'down'))
      .catch(() => setStatus('down'));
  }, []);

  return (
    <Container maxWidth="md">
      <Box sx={{ py: 6 }}>
        <Stack spacing={2}>
          <Typography variant="h4" component="h1">
            Личные финансы
          </Typography>
          <Stack direction="row" spacing={1} alignItems="center">
            <Typography>Бэкенд:</Typography>
            <Chip
              size="small"
              label={status === 'checking' ? 'проверка' : status === 'up' ? 'доступен' : 'недоступен'}
              color={status === 'up' ? 'success' : status === 'down' ? 'error' : 'default'}
            />
          </Stack>
          <Alert severity="info">Каркас приложения. Экраны добавляются по спецификации specs/08-ui.md.</Alert>
        </Stack>
      </Box>
    </Container>
  );
}
