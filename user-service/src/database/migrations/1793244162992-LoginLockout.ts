import type { MigrationInterface, QueryRunner } from 'typeorm';

export class LoginLockout1793244162992 implements MigrationInterface {
  async up(queryRunner: QueryRunner): Promise<void> {
    await queryRunner.query(`
      ALTER TABLE "users"
        ADD COLUMN "failed_attempts" integer NOT NULL DEFAULT 0,
        ADD COLUMN "locked_until" timestamptz
    `);
  }

  async down(queryRunner: QueryRunner): Promise<void> {
    await queryRunner.query(`
      ALTER TABLE "users"
        DROP COLUMN "locked_until",
        DROP COLUMN "failed_attempts"
    `);
  }
}
