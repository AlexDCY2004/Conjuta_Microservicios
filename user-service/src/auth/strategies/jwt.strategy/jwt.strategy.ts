import {
  Injectable,
  UnauthorizedException,
} from '@nestjs/common';

import {
  ConfigService,
} from '@nestjs/config';

import {
  PassportStrategy,
} from '@nestjs/passport';

import {
  ExtractJwt,
  Strategy,
} from 'passport-jwt';

import {
  UsersService,
} from '../../../user/user.service.js';

import type {
  AuthenticatedUser,
} from '../../interfaces/authenticated-user/authenticated-user.interface.js';

import type {
  JwtPayload,
} from '../../interfaces/jwt-payload/jwt-payload.interface.js';

@Injectable()
export class JwtStrategy
  extends PassportStrategy(
    Strategy,
    'jwt',
  ) {

  constructor(

    configService:
      ConfigService,

    private readonly usersService:
      UsersService,
  ) {

    super({

      /*
       * Authorization:
       * Bearer eyJ...
       */
      jwtFromRequest:
        ExtractJwt
          .fromAuthHeaderAsBearerToken(),

      ignoreExpiration:
        false,

      secretOrKey:
        configService
          .getOrThrow<string>(
            'JWT_SECRET',
          ),

      issuer:
        configService
          .getOrThrow<string>(
            'JWT_ISSUER',
          ),

      audience:
        configService
          .getOrThrow<string>(
            'JWT_AUDIENCE',
          ),

      algorithms: [
        'HS256',
      ],
    });
  }

  async validate(
    payload:
      JwtPayload,
  ): Promise<AuthenticatedUser> {

    /*
     * Evita aceptar otro tipo
     * de JWT.
     */
    if (
      payload.typ !==
      'access'
    ) {

      throw new UnauthorizedException(
        'Token inválido',
      );
    }

    /*
     * ====================================
     * AQUÍ SE OBTIENEN LOS ROLES REALES
     * ====================================
     *
     * users
     *   ↓
     * user_roles
     *   ↓
     * roles
     */

    const user =
      await this.usersService
        .findActiveWithRoles(
          payload.sub,
        );

    if (!user) {

      throw new UnauthorizedException(
        'Usuario no autorizado',
      );
    }

    /*
     * Solamente asignaciones activas.
     */
    const roles =
      user.userRoles
        ?.filter(
          (userRole) =>
            userRole.role.estado &&
            userRole.role !==
              undefined &&

            userRole.role !==
              null &&

            userRole.role.estado,
        )

        .map(
          (userRole) =>
            userRole.role.rol,
        ) ?? [];

    /*
     * request.user recibirá este objeto.
     */
    return {

      userId:
        user.id,

      username:
        user.username,

      email:
        user.email,

      roles: [
        ...new Set(
          roles,
        ),
      ],
    };
  }
}