import {
  type ArgumentsHost,
  Catch,
  type ExceptionFilter,
  HttpException,
  HttpStatus,
  Logger,
} from '@nestjs/common';
import { ERROR_CODES, type ApiError, type ErrorCode } from '@rhrosa/contracts';
import { Prisma } from '@rhrosa/database';
import type { Response } from 'express';
import { AppError } from './app-error.js';

const STATUS_CODES: Partial<Record<number, ErrorCode>> = {
  [HttpStatus.BAD_REQUEST]: ERROR_CODES.VALIDATION_FAILED,
  [HttpStatus.UNAUTHORIZED]: ERROR_CODES.UNAUTHORIZED,
  [HttpStatus.FORBIDDEN]: ERROR_CODES.FORBIDDEN,
  [HttpStatus.NOT_FOUND]: ERROR_CODES.NOT_FOUND,
  [HttpStatus.CONFLICT]: ERROR_CODES.CONFLICT,
  [HttpStatus.TOO_MANY_REQUESTS]: ERROR_CODES.RATE_LIMITED,
};

interface Mapped {
  status: number;
  body: ApiError;
}

/**
 * Toda resposta de erro sai no formato { error: { code, message, details? } }.
 * Erros inesperados viram 500 genérico: a mensagem real vai só para o log.
 */
export function mapException(exception: unknown): Mapped {
  if (exception instanceof AppError) {
    return {
      status: exception.status,
      body: {
        error: { code: exception.code, message: exception.message, details: exception.details },
      },
    };
  }

  if (exception instanceof HttpException) {
    const status = exception.getStatus();
    const response = exception.getResponse();
    const message =
      typeof response === 'object' && response && 'message' in response
        ? String((response as { message: unknown }).message)
        : exception.message;
    return {
      status,
      body: { error: { code: STATUS_CODES[status] ?? ERROR_CODES.INTERNAL, message } },
    };
  }

  if (exception instanceof Prisma.PrismaClientKnownRequestError) {
    if (exception.code === 'P2025') {
      return {
        status: HttpStatus.NOT_FOUND,
        body: { error: { code: ERROR_CODES.NOT_FOUND, message: 'Registro não encontrado' } },
      };
    }
    if (exception.code === 'P2002') {
      return {
        status: HttpStatus.CONFLICT,
        body: { error: { code: ERROR_CODES.CONFLICT, message: 'Registro duplicado' } },
      };
    }
  }

  return {
    status: HttpStatus.INTERNAL_SERVER_ERROR,
    body: { error: { code: ERROR_CODES.INTERNAL, message: 'Erro interno' } },
  };
}

@Catch()
export class AllExceptionsFilter implements ExceptionFilter {
  private readonly logger = new Logger(AllExceptionsFilter.name);

  catch(exception: unknown, host: ArgumentsHost) {
    const res = host.switchToHttp().getResponse<Response>();
    const { status, body } = mapException(exception);
    if (status >= 500) {
      this.logger.error(exception instanceof Error ? exception : String(exception));
    }
    const retry = (body.error.details as { retryAfterSeconds?: number } | undefined)?.retryAfterSeconds;
    if (status === HttpStatus.TOO_MANY_REQUESTS && typeof retry === 'number') {
      res.setHeader('Retry-After', String(retry));
    }
    res.status(status).json(body);
  }
}
