import { useTheme } from '@mui/material';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ThemeModeProvider, ThemeToggle } from './theme';

function Mode() {
  return <div data-testid="mode">{useTheme().palette.mode}</div>;
}

function renderWithTheme() {
  return render(
    <ThemeModeProvider>
      <ThemeToggle />
      <Mode />
    </ThemeModeProvider>,
  );
}

/** jsdom не реализует matchMedia: подставляем системную тему. */
function stubSystemTheme(dark: boolean) {
  vi.stubGlobal(
    'matchMedia',
    (query: string) => ({
      matches: dark && query.includes('dark'),
      media: query,
      addEventListener: () => {},
      removeEventListener: () => {},
      addListener: () => {},
      removeListener: () => {},
    }),
  );
}

describe('Переключатель темы', () => {
  afterEach(() => {
    // unstubAllGlobals снёс бы и общий localStorage из setup, поэтому убираем только matchMedia
    Reflect.deleteProperty(globalThis, 'matchMedia');
  });

  it('по умолчанию следует системной тёмной теме', () => {
    stubSystemTheme(true);
    renderWithTheme();
    expect(screen.getByTestId('mode')).toHaveTextContent('dark');
  });

  it('по умолчанию следует системной светлой теме', () => {
    stubSystemTheme(false);
    renderWithTheme();
    expect(screen.getByTestId('mode')).toHaveTextContent('light');
  });

  it('явный выбор перекрывает системную тему и сохраняется', async () => {
    stubSystemTheme(true);
    const user = userEvent.setup();
    renderWithTheme();

    await user.click(screen.getByRole('button', { name: 'Тема оформления' }));
    await user.click(screen.getByRole('menuitem', { name: 'Светлая' }));

    expect(screen.getByTestId('mode')).toHaveTextContent('light');
    expect(localStorage.getItem('lazy-ledger.theme')).toBe('light');
  });

  it('сохранённый выбор применяется при запуске', () => {
    stubSystemTheme(false);
    localStorage.setItem('lazy-ledger.theme', 'dark');
    renderWithTheme();
    expect(screen.getByTestId('mode')).toHaveTextContent('dark');
  });

  it('«Системная» сбрасывает сохранённый выбор', async () => {
    stubSystemTheme(false);
    localStorage.setItem('lazy-ledger.theme', 'dark');
    const user = userEvent.setup();
    renderWithTheme();

    await user.click(screen.getByRole('button', { name: 'Тема оформления' }));
    await user.click(screen.getByRole('menuitem', { name: 'Системная' }));

    expect(screen.getByTestId('mode')).toHaveTextContent('light');
    expect(localStorage.getItem('lazy-ledger.theme')).toBeNull();
  });
});
