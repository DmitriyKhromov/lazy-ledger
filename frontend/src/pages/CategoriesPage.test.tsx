import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import { mockApi, problem, renderApp } from '../test/utils';
import CategoriesPage from './CategoriesPage';

const categories = [
  { id: 'c1', name: 'Зарплата', type: 'INCOME' },
  { id: 'c2', name: 'Еда', type: 'EXPENSE' },
];

describe('UI-003: категории', () => {
  it('показывает категории по типам', async () => {
    mockApi({ 'GET /api/categories': { body: categories } });
    renderApp(<CategoriesPage />);

    const income = await screen.findByRole('list', { name: 'Доходы' });
    const expense = screen.getByRole('list', { name: 'Расходы' });
    expect(within(income).getByText('Зарплата')).toBeInTheDocument();
    expect(within(expense).getByText('Еда')).toBeInTheDocument();
  });

  it('создаёт категорию с выбранным типом', async () => {
    const api = mockApi({
      'GET /api/categories': { body: categories },
      'POST /api/categories': { status: 201, body: { id: 'c3', name: 'Подарки', type: 'INCOME' } },
    });
    renderApp(<CategoriesPage />);

    await userEvent.click(await screen.findByRole('button', { name: 'Создать категорию' }));
    await userEvent.type(screen.getByLabelText('Название'), 'Подарки');
    await userEvent.click(screen.getByRole('combobox', { name: 'Тип' }));
    await userEvent.click(await screen.findByRole('option', { name: 'Доход' }));
    await userEvent.click(screen.getByRole('button', { name: 'Сохранить' }));

    await screen.findByText('Категория создана');
    expect(api.find('POST', '/api/categories')[0].body).toEqual({ name: 'Подарки', type: 'INCOME' });
  });

  it('конфликт имени показывается у поля', async () => {
    mockApi({
      'GET /api/categories': { body: categories },
      'POST /api/categories': problem(409, 'CATEGORY_NAME_TAKEN', 'Категория с таким названием уже существует'),
    });
    renderApp(<CategoriesPage />);

    await userEvent.click(await screen.findByRole('button', { name: 'Создать категорию' }));
    await userEvent.type(screen.getByLabelText('Название'), 'еда');
    await userEvent.click(screen.getByRole('button', { name: 'Сохранить' }));

    expect(await screen.findByText('Категория с таким названием уже существует')).toBeInTheDocument();
  });

  it('удаление категории требует подтверждения', async () => {
    const api = mockApi({
      'GET /api/categories': { body: categories },
      'DELETE /api/categories/c2': { status: 204 },
    });
    renderApp(<CategoriesPage />);

    await userEvent.click(await screen.findByRole('button', { name: 'Удалить Еда' }));
    const dialog = await screen.findByRole('dialog');
    expect(api.find('DELETE', '/api/categories/c2')).toHaveLength(0);
    await userEvent.click(within(dialog).getByRole('button', { name: 'Удалить' }));

    await screen.findByText('Категория удалена');
    expect(api.find('DELETE', '/api/categories/c2')).toHaveLength(1);
  });
});
