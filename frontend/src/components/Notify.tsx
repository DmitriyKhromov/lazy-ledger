import { Alert, Snackbar } from '@mui/material';
import { createContext, useCallback, useContext, useMemo, useState, type ReactNode } from 'react';

type Severity = 'success' | 'error' | 'info' | 'warning';

interface NotifyValue {
  notify: (message: string, severity?: Severity) => void;
}

const NotifyContext = createContext<NotifyValue>({ notify: () => undefined });

export function NotifyProvider({ children }: { children: ReactNode }) {
  const [current, setCurrent] = useState<{ message: string; severity: Severity; key: number } | null>(null);

  const notify = useCallback((message: string, severity: Severity = 'info') => {
    setCurrent({ message, severity, key: Date.now() });
  }, []);
  const value = useMemo(() => ({ notify }), [notify]);

  return (
    <NotifyContext.Provider value={value}>
      {children}
      <Snackbar
        key={current?.key}
        open={current !== null}
        autoHideDuration={6000}
        onClose={() => setCurrent(null)}
        anchorOrigin={{ vertical: 'bottom', horizontal: 'center' }}
      >
        {current ? (
          <Alert severity={current.severity} variant="filled" onClose={() => setCurrent(null)}>
            {current.message}
          </Alert>
        ) : undefined}
      </Snackbar>
    </NotifyContext.Provider>
  );
}

export function useNotify(): NotifyValue['notify'] {
  return useContext(NotifyContext).notify;
}
