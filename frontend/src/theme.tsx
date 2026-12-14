import BrightnessAuto from '@mui/icons-material/BrightnessAuto';
import DarkMode from '@mui/icons-material/DarkMode';
import LightMode from '@mui/icons-material/LightMode';
import {
  CssBaseline,
  IconButton,
  ListItemIcon,
  ListItemText,
  Menu,
  MenuItem,
  ThemeProvider,
  Tooltip,
  createTheme,
  useMediaQuery,
} from '@mui/material';
import { createContext, useCallback, useContext, useMemo, useState, type ReactNode } from 'react';

/** Выбор пользователя: `system` — следовать настройке ОС (по умолчанию). */
export type ThemePreference = 'system' | 'light' | 'dark';

const STORAGE_KEY = 'lazy-ledger.theme';

interface ThemeModeValue {
  preference: ThemePreference;
  /** Фактическая тема с учётом системной. */
  mode: 'light' | 'dark';
  setPreference: (value: ThemePreference) => void;
}

const ThemeModeContext = createContext<ThemeModeValue>({
  preference: 'system',
  mode: 'light',
  setPreference: () => {},
});

function readPreference(): ThemePreference {
  try {
    const stored = localStorage.getItem(STORAGE_KEY);
    return stored === 'light' || stored === 'dark' ? stored : 'system';
  } catch {
    return 'system';
  }
}

export function ThemeModeProvider({ children }: { children: ReactNode }) {
  const [preference, setPreferenceState] = useState<ThemePreference>(readPreference);
  // Подписывается на смену системной темы, поэтому в режиме `system` интерфейс переключается сам
  const systemDark = useMediaQuery('(prefers-color-scheme: dark)');
  const mode = preference === 'system' ? (systemDark ? 'dark' : 'light') : preference;

  const setPreference = useCallback((value: ThemePreference) => {
    setPreferenceState(value);
    try {
      if (value === 'system') localStorage.removeItem(STORAGE_KEY);
      else localStorage.setItem(STORAGE_KEY, value);
    } catch {
      // хранилище недоступно — выбор действует до перезагрузки
    }
  }, []);

  const theme = useMemo(() => createTheme({ palette: { mode } }), [mode]);
  const value = useMemo(() => ({ preference, mode, setPreference }), [preference, mode, setPreference]);

  return (
    <ThemeModeContext.Provider value={value}>
      <ThemeProvider theme={theme}>
        <CssBaseline />
        {children}
      </ThemeProvider>
    </ThemeModeContext.Provider>
  );
}

export function useThemeMode() {
  return useContext(ThemeModeContext);
}

const options: { value: ThemePreference; label: string; icon: ReactNode }[] = [
  { value: 'system', label: 'Системная', icon: <BrightnessAuto fontSize="small" /> },
  { value: 'light', label: 'Светлая', icon: <LightMode fontSize="small" /> },
  { value: 'dark', label: 'Тёмная', icon: <DarkMode fontSize="small" /> },
];

/** Кнопка выбора темы: системная, светлая или тёмная. */
export function ThemeToggle() {
  const { preference, mode, setPreference } = useThemeMode();
  const [anchor, setAnchor] = useState<HTMLElement | null>(null);

  return (
    <>
      <Tooltip title="Тема оформления">
        <IconButton color="inherit" aria-label="Тема оформления" onClick={(e) => setAnchor(e.currentTarget)}>
          {mode === 'dark' ? <DarkMode /> : <LightMode />}
        </IconButton>
      </Tooltip>
      <Menu anchorEl={anchor} open={anchor !== null} onClose={() => setAnchor(null)}>
        {options.map((option) => (
          <MenuItem
            key={option.value}
            selected={option.value === preference}
            onClick={() => {
              setPreference(option.value);
              setAnchor(null);
            }}
          >
            <ListItemIcon>{option.icon}</ListItemIcon>
            <ListItemText>{option.label}</ListItemText>
          </MenuItem>
        ))}
      </Menu>
    </>
  );
}
