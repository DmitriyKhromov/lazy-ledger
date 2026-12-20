import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import { mockApi, renderApp } from '../test/utils';
import RulesTab from './RulesTab';

const categories = [
  { id: 'c1', name: 'Зарплата', type: 'INCOME' },
  { id: 'c2', name: 'Еда', type: 'EXPENSE' },
];
const rules = [
  { id: 'r1', pattern: 'кофе', categoryId: 'c2', categoryName: 'Еда', position: 1 },
  { id: 'r2', pattern: 'зарплата', categoryId: 'c1', categoryName: 'Зарплата', position: 2 },
];

describe('UI-003: правила', () => {
  it('показывает упорядоченный список правил', async () => {
    mockApi({
      'GET /api/rules': { body: rules },
      'GET /api/categories': { body: categories },
    });
    renderApp(<RulesTab />);

    await screen.findByText('кофе');
    const rows = screen.getAllByRole('row');
    expect(within(rows[1]).getByText('кофе')).toBeInTheDocument();
    expect(within(rows[2]).getByText('зарплата')).toBeInTheDocument();
  });

  it('кнопки вверх/вниз меняют порядок через PUT /rules/order', async () => {
    const api = mockApi({
      'GET /api/rules': { body: rules },
      'GET /api/categories': { body: categories },
      'PUT /api/rules/order': { body: [rules[1], rules[0]] },
    });
    renderApp(<RulesTab />);

    await userEvent.click(await screen.findByRole('button', { name: 'Ниже: кофе' }));

    await waitFor(() => expect(api.find('PUT', '/api/rules/order')).toHaveLength(1));
    expect(api.find('PUT', '/api/rules/order')[0].body).toEqual({ ruleIds: ['r2', 'r1'] });
  });

  it('первую строку нельзя поднять выше, последнюю опустить ниже', async () => {
    mockApi({
      'GET /api/rules': { body: rules },
      'GET /api/categories': { body: categories },
    });
    renderApp(<RulesTab />);

    expect(await screen.findByRole('button', { name: 'Выше: кофе' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Ниже: зарплата' })).toBeDisabled();
  });

  it('создаёт правило', async () => {
    const api = mockApi({
      'GET /api/rules': { body: rules },
      'GET /api/categories': { body: categories },
      'POST /api/rules': { status: 201, body: { id: 'r3', pattern: 'такси', categoryId: 'c2', categoryName: 'Еда', position: 3 } },
    });
    renderApp(<RulesTab />);

    await userEvent.click(await screen.findByRole('button', { name: 'Создать правило' }));
    await userEvent.type(screen.getByLabelText('Подстрока в описании'), 'такси');
    await userEvent.click(screen.getByRole('combobox', { name: 'Категория' }));
    await userEvent.click(await screen.findByRole('option', { name: /Еда/ }));
    await userEvent.click(screen.getByRole('button', { name: 'Сохранить' }));

    await screen.findByText('Правило создано');
    expect(api.find('POST', '/api/rules')[0].body).toEqual({ pattern: 'такси', categoryId: 'c2' });
  });

  it('«Применить к неразнесённым операциям» показывает результат', async () => {
    mockApi({
      'GET /api/rules': { body: rules },
      'GET /api/categories': { body: categories },
      'POST /api/rules/apply': { body: { categorized: 4 } },
    });
    renderApp(<RulesTab />);

    await userEvent.click(await screen.findByRole('button', { name: 'Применить к неразнесённым операциям' }));

    expect(await screen.findByText('Разнесено операций: 4')).toBeInTheDocument();
  });

  it('контур общего счёта: создание и применение уходят с accountId', async () => {
    const api = mockApi({
      'GET /api/rules': { body: rules },
      'GET /api/categories': { body: categories },
      'POST /api/rules': {
        status: 201,
        body: { id: 'r3', pattern: 'такси', categoryId: 'c2', categoryName: 'Еда', position: 3, accountId: 's1' },
      },
      'POST /api/rules/apply': { body: { categorized: 2 } },
    });
    renderApp(<RulesTab accountId="s1" />);

    await screen.findByText('кофе');
    expect(api.find('GET', '/api/rules')[0].query.get('accountId')).toBe('s1');
    expect(api.find('GET', '/api/categories')[0].query.get('accountId')).toBe('s1');

    await userEvent.click(screen.getByRole('button', { name: 'Создать правило' }));
    await userEvent.type(screen.getByLabelText('Подстрока в описании'), 'такси');
    await userEvent.click(screen.getByRole('combobox', { name: 'Категория' }));
    await userEvent.click(await screen.findByRole('option', { name: /Еда/ }));
    await userEvent.click(screen.getByRole('button', { name: 'Сохранить' }));
    await screen.findByText('Правило создано');
    expect(api.find('POST', '/api/rules')[0].body).toEqual({ pattern: 'такси', categoryId: 'c2', accountId: 's1' });

    await userEvent.click(await screen.findByRole('button', { name: 'Применить к неразнесённым операциям' }));
    expect(await screen.findByText('Разнесено операций: 2')).toBeInTheDocument();
    expect(api.find('POST', '/api/rules/apply')[0].body).toEqual({ accountId: 's1' });
  });
});
