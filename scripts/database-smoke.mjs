import { execFileSync } from 'node:child_process';
import assert from 'node:assert/strict';

// Restores a memory-held dump into a new temporary database, never over the live database.
// Run while the workspace is idle: comparing live counts is not a shared-snapshot concurrency check.
const docker = (...args) => execFileSync('docker', ['compose', 'exec', '-T', 'database', ...args], {maxBuffer: 32 * 1024 * 1024});
const temporary = `caseline_restore_check_${process.pid}`;
const counts = database => docker('psql', '-U', 'caseline', '-d', database, '-At', '-c',
  "SELECT (SELECT COUNT(*) FROM fraud_case), (SELECT COUNT(*) FROM evidence), (SELECT COUNT(*) FROM audit_event);").toString().trim();
const dump = docker('pg_dump', '-U', 'caseline', '-d', 'caseline', '-Fc');
const expected = counts('caseline');
let created = false;
try {
  docker('createdb', '-U', 'caseline', temporary); created = true;
  execFileSync('docker', ['compose', 'exec', '-T', 'database', 'pg_restore', '-U', 'caseline', '-d', temporary, '--exit-on-error', '--no-owner'], {input:dump, maxBuffer:32 * 1024 * 1024});
  assert.equal(counts(temporary), expected);
  console.log(`PASS PostgreSQL backup/restore: case|evidence|audit counts ${expected}`);
} finally {
  if (created) docker('dropdb', '-U', 'caseline', temporary);
}
