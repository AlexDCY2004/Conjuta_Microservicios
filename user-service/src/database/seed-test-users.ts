import * as argon2 from 'argon2';
import dataSource from './data-source.js';
import { Role } from '../roles/entities/role.entity.js';
import { UserRole } from '../user-roles/entities/user-role.entity.js';
import { User } from '../user/entities/user.entity.js';

async function seedTestUsers(): Promise<void> {
  const password = process.env.TEST_USER_PASSWORD;
  const dbHost = process.env.DB_HOST ?? '';
  const localDatabase = /^(localhost|127\.0\.0\.1|::1)$/.test(dbHost);
  const explicitDockerTestDatabase =
    process.env.ALLOW_DOCKER_TEST_SEED === 'true' &&
    dbHost === 'user-db';

  if (
    process.env.NODE_ENV !== 'test' ||
    (!localDatabase && !explicitDockerTestDatabase) ||
    !process.env.DB_DATABASE?.endsWith('_test') ||
    !password || password.length < 12 || password.length > 128
  ) {
    throw new Error('Usa NODE_ENV=test, una base local o user-db terminada en _test y TEST_USER_PASSWORD de 12 a 128 caracteres.');
  }

  const passwordHash = await argon2.hash(password, { type: argon2.argon2id });
  await dataSource.initialize();
  try {
    await dataSource.transaction(async (manager) => {
      const users = manager.getRepository(User);
      const roles = manager.getRepository(Role);
      const userRoles = manager.getRepository(UserRole);
      const fixtures = [
        { rol: 'admin', cedula: '0000000001' },
        { rol: 'operador', cedula: '0000000002' },
        { rol: 'cliente', cedula: '0000000003' },
      ];

      for (const { rol, cedula } of fixtures) {
        const username = `prueba_${rol}`;
        const email = `${username}@secureshop.test`;
        const existing = await users.findOneBy({ username });
        if (existing && (existing.email !== email || existing.cedula !== cedula)) {
          throw new Error(`El usuario ${username} ya existe con otros datos.`);
        }

        const role = await roles.save({
          ...(await roles.findOneBy({ rol })),
          rol,
          estado: true,
        });
        const user = await users.save({
          ...existing,
          username,
          email,
          cedula,
          nombres: 'Cuenta',
          apellidos: 'De Prueba',
          fechaNacimiento: '2000-01-01',
          passwordHash,
          estado: true,
          failedAttempts: 0,
          lockedUntil: null,
        });
        await userRoles.save({ userId: user.id, roleId: role.id });
      }
    });
    console.log('Cuentas locales disponibles: prueba_admin, prueba_operador, prueba_cliente.');
  } finally {
    await dataSource.destroy();
  }
}

seedTestUsers().catch((error: unknown) => {
  console.error(error instanceof Error ? error.message : 'No se pudieron cargar las cuentas de prueba.');
  process.exitCode = 1;
});
