import { createHash, randomBytes, randomUUID } from 'node:crypto';
import { Injectable } from '@nestjs/common';
import { DataSource } from 'typeorm';
import type { EntityManager } from 'typeorm';
import { User } from '../user/entities/user.entity.js';

interface Session {
  user_id: string;
  family_id: string;
  expires_at: Date;
  used_at: Date | null;
  revoked_at: Date | null;
}

@Injectable()
export class RefreshSessionsService {
  constructor(private readonly database: DataSource) {}

  async start(userId: string): Promise<string> {
    return this.database.transaction(async (manager) => {
      await manager.query('DELETE FROM refresh_sessions WHERE user_id = $1 AND expires_at <= now()', [userId]);
      return this.insert(manager, userId, randomUUID(), new Date(Date.now() + 7 * 24 * 60 * 60 * 1000));
    });
  }

  async rotate(raw: string): Promise<{ userId: string; refreshToken: string } | null> {
    return this.database.transaction(async (manager) => {
      const hash = this.hash(raw);
      const session = await this.lockSession(manager, hash);
      if (!session || session.expires_at <= new Date() || session.revoked_at) return null;
      if (session.used_at) {
        await this.revokeFamily(manager, session.family_id);
        return null;
      }
      await manager.query('UPDATE refresh_sessions SET used_at = now() WHERE token_hash = $1', [hash]);
      const refreshToken = await this.insert(manager, session.user_id, session.family_id, session.expires_at);
      return { userId: session.user_id, refreshToken };
    });
  }

  async revoke(raw: string): Promise<void> {
    await this.database.transaction(async (manager) => {
      const session = await this.lockSession(manager, this.hash(raw));
      if (session) await this.revokeFamily(manager, session.family_id);
    });
  }

  private async lockSession(manager: EntityManager, hash: string): Promise<Session | null> {
    const [initial] = await manager.query<Pick<Session, 'user_id'>[]>(
      'SELECT user_id FROM refresh_sessions WHERE token_hash = $1', [hash],
    );
    if (!initial) return null;
    const user = await manager.findOne(User, {
      where: { id: initial.user_id, estado: true },
      lock: { mode: 'pessimistic_write' },
    });
    if (!user) return null;
    const [session] = await manager.query<Session[]>(
      'SELECT user_id, family_id, expires_at, used_at, revoked_at FROM refresh_sessions WHERE token_hash = $1', [hash],
    );
    return session ?? null;
  }

  private async revokeFamily(manager: EntityManager, familyId: string): Promise<void> {
    await manager.query('UPDATE refresh_sessions SET revoked_at = now() WHERE family_id = $1 AND revoked_at IS NULL', [familyId]);
  }

  private async insert(manager: EntityManager, userId: string, familyId: string, expiresAt: Date): Promise<string> {
    const raw = randomBytes(32).toString('base64url');
    await manager.query(
      'INSERT INTO refresh_sessions (token_hash, user_id, family_id, expires_at) VALUES ($1, $2, $3, $4)',
      [this.hash(raw), userId, familyId, expiresAt],
    );
    return raw;
  }

  private hash(raw: string): string {
    return createHash('sha256').update(raw).digest('hex');
  }
}
