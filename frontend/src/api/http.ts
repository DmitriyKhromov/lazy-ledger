import type { Schemas } from './client';

export type FieldError = Schemas['FieldError'];

/** Ошибка API: разобранный ответ RFC 7807 (или сетевая ошибка со status=0). */
export class ApiError extends Error {
  constructor(
    public readonly status: number,
    public readonly code: string,
    message: string,
    public readonly fieldErrors: FieldError[] = [],
    public readonly problem?: Partial<Schemas['ImportProblem']>,
  ) {
    super(message);
    this.name = 'ApiError';
  }

  /** Сообщение об ошибке конкретного поля запроса. */
  fieldMessage(field: string): string | undefined {
    return this.fieldErrors.find((e) => e.field === field)?.message;
  }
}

interface Result<T> {
  data?: T;
  error?: unknown;
  response: Response;
}

/** Возвращает данные успешного ответа или бросает {@link ApiError}. */
export async function unwrap<T>(request: Promise<Result<T>>): Promise<T> {
  let result: Result<T>;
  try {
    result = await request;
  } catch {
    throw new ApiError(0, 'NETWORK_ERROR', 'Нет связи с сервером');
  }
  if (result.response.ok) return result.data as T;
  const problem = (result.error ?? {}) as Partial<Schemas['ImportProblem']>;
  throw new ApiError(
    result.response.status,
    problem.code ?? 'ERROR',
    problem.detail ?? problem.title ?? `Ошибка ${result.response.status}`,
    problem.errors ?? [],
    problem,
  );
}

export function errorMessage(error: unknown): string {
  if (error instanceof ApiError) return error.message;
  if (error instanceof Error) return error.message;
  return 'Неизвестная ошибка';
}
