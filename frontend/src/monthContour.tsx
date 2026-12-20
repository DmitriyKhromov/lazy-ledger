import { createContext, useContext, useMemo, useState, type ReactNode } from 'react';
import { currentMonth } from './format';

interface MonthContourValue {
  month: string;
  accountId: string;
  setMonth: (month: string) => void;
  setAccountId: (accountId: string) => void;
}

const MonthContourContext = createContext<MonthContourValue | null>(null);

/** Общий месяц и контур экранов «Бюджет» и «Отчёт» на время открытого приложения. */
export function MonthContourProvider({ children }: { children: ReactNode }) {
  const [month, setMonth] = useState(currentMonth);
  const [accountId, setAccountId] = useState('');
  const value = useMemo(
    () => ({ month, accountId, setMonth, setAccountId }),
    [month, accountId],
  );
  return <MonthContourContext.Provider value={value}>{children}</MonthContourContext.Provider>;
}

export function useMonthContour(): MonthContourValue {
  const value = useContext(MonthContourContext);
  if (!value) throw new Error('MonthContourProvider не найден');
  return value;
}
