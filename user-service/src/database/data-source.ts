import 'dotenv/config';

import {
  DataSource,
} from 'typeorm';

import {
  Role,
} from '../roles/entities/role.entity.js';

import {
  UserRole,
} from '../user-roles/entities/user-role.entity.js';

import {
  User,
} from '../user/entities/user.entity.js';

function required(
  key: string,
): string {

  const value =
    process.env[key];

  if (!value) {
    throw new Error(
      `Variable requerida no definida: ${key}`,
    );
  }

  return value;
}

export default new DataSource({

  type:
    'postgres',

  host:
    required(
      'DB_HOST',
    ),

  port:
    Number(
      required(
        'DB_PORT',
      ),
    ),

  username:
    required(
      'DB_USERNAME',
    ),

  password:
    required(
      'DB_PASSWORD',
    ),

  database:
    required(
      'DB_DATABASE',
    ),

  ssl:
    process.env.DB_SSL === 'true'
      ? { rejectUnauthorized: true }
      : false,

  entities: [
    User,
    Role,
    UserRole,
  ],

  migrations: [
    'dist/database/migrations/*.js',
  ],

  synchronize:
    false,

  logging: [
    'error',
  ],
});
