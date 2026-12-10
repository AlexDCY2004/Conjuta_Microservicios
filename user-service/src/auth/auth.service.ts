import {
  Injectable,
  OnModuleInit,
  UnauthorizedException,
} from '@nestjs/common';

import {
  ConfigService,
} from '@nestjs/config';

import {
  JwtService,
} from '@nestjs/jwt';

import * as argon2 from 'argon2';

import {
  randomBytes,
} from 'node:crypto';

import {
  UsersService,
} from '../user/user.service.js';

import {
  LoginDto,
} from './dto/login.dto/login.dto.js';

import type {
  JwtPayload,
} from './interfaces/jwt-payload/jwt-payload.interface.js';

import { RefreshSessionsService } from './refresh-sessions.service.js';

@Injectable()
export class AuthService
  implements OnModuleInit {

  private dummyHash =
    '';

  constructor(

    private readonly usersService:
      UsersService,

    private readonly jwtService:
      JwtService,

    private readonly configService:
      ConfigService,
    private readonly sessions: RefreshSessionsService,
  ) {}

  async onModuleInit():
    Promise<void> {

    /*
     * Hash ficticio para reducir
     * diferencias temporales entre:
     *
     * usuario inexistente
     * contraseña incorrecta.
     */
    this.dummyHash =
      await argon2.hash(
        randomBytes(32)
          .toString('hex'),
        {
          type:
            argon2.argon2id,
        },
      );
  }

  async login(
    dto: LoginDto,
  ) {

    const user =
      await this.usersService
        .findForAuthentication(
          dto.identifier,
        );

    /*
     * Aunque no exista el usuario,
     * ejecutamos argon2.verify()
     * contra un hash ficticio.
     */
    const hash =
      user?.passwordHash ??
      this.dummyHash;

    const validPassword =
      await argon2.verify(
        hash,
        dto.password,
      );

    if (
      !user ||
      !(await this.usersService.recordLoginAttempt(user.id, hash, validPassword))
    ) {

      throw new UnauthorizedException(
        'Credenciales inválidas',
      );
    }

    /*
     * IMPORTANTE:
     *
     * El JWT solamente identifica
     * al usuario.
     *
     * NO almacena roles.
     */
    return this.issue(user.id, () => this.sessions.start(user.id));
  }

  async refresh(raw: string) {
    const session = await this.sessions.rotate(raw);
    if (!session) throw new UnauthorizedException('Refresh token inválido');
    return this.issue(session.userId, () => Promise.resolve(session.refreshToken));
  }

  logout(raw: string) {
    return this.sessions.revoke(raw);
  }

  private async issue(userId: string, refresh: () => Promise<string>) {
    const user = await this.usersService.findActiveWithRoles(userId);
    if (!user) throw new UnauthorizedException('Usuario no autorizado');

    const payload: JwtPayload = { sub: user.id, username: user.username, typ: 'access' };
    const accessToken = await this.jwtService.signAsync(payload);
    const roles = user.userRoles
      ?.filter((assignment) => assignment.role?.estado)
      .map((assignment) => assignment.role.rol) ?? [];

    return {
      accessToken,
      refreshToken: await refresh(),
      tokenType: 'Bearer',
      expiresIn: this.configService.get<number>('JWT_EXPIRES_IN_SECONDS') ?? 900,
      user: {
        id: user.id,
        username: user.username,
        email: user.email,
        roles: [...new Set(roles)],
      },
    };
  }
}
