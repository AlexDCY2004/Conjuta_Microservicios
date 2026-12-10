import type { MigrationInterface, QueryRunner } from 'typeorm';

export class RefreshSessions1793244162993 implements MigrationInterface {
  async up(queryRunner: QueryRunner): Promise<void> {
    await queryRunner.query(`
      CREATE TABLE refresh_sessions (
        token_hash char(64) PRIMARY KEY,
        user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
        family_id uuid NOT NULL,
        expires_at timestamptz NOT NULL,
        used_at timestamptz,
        revoked_at timestamptz
      )
    `);
    await queryRunner.query('CREATE INDEX idx_refresh_sessions_family ON refresh_sessions(family_id)');
    await queryRunner.query('CREATE INDEX idx_refresh_sessions_user_expiry ON refresh_sessions(user_id, expires_at)');
  }

  async down(queryRunner: QueryRunner): Promise<void> {
    await queryRunner.query('DROP TABLE refresh_sessions');
  }
}
