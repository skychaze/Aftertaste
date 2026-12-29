import assert from 'node:assert/strict';
import { generateKeyPairSync } from 'node:crypto';
import { mkdtempSync, readFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { inflateRawSync } from 'node:zlib';
import { parse } from 'yaml';
import {
  buildUiOtaBundle,
  canonicalManifestPayload,
  CORE_UI_FILES,
  readPinnedKotlinConstants,
  verifyManifest,
} from './ota-ui.ts';

const rootDir = fileURLToPath(new URL('../../', import.meta.url));

function listZipEntries(zip: Buffer): Map<string, Buffer> {
  const entries = new Map<string, Buffer>();
  let offset = 0;
  while (offset + 4 <= zip.length && zip.readUInt32LE(offset) === 0x04034b50) {
    const compressedSize = zip.readUInt32LE(offset + 18);
    const nameLen = zip.readUInt16LE(offset + 26);
    const extraLen = zip.readUInt16LE(offset + 28);
    const name = zip.subarray(offset + 30, offset + 30 + nameLen).toString('utf8');
    const dataStart = offset + 30 + nameLen + extraLen;
    const compressed = zip.subarray(dataStart, dataStart + compressedSize);
    entries.set(name, inflateRawSync(compressed));
    offset = dataStart + compressedSize;
  }
  return entries;
}

test('buildUiOtaBundle creates deterministic signed zip, verifies signature, and rejects tampering', () => {
  const { privateKey, publicKey } = generateKeyPairSync('ec', { namedCurve: 'prime256v1' });
  const privateKeyPem = privateKey.export({ type: 'pkcs8', format: 'pem' }).toString();
  const publicKeySpkiB64 = (publicKey.export({ type: 'spki', format: 'der' }) as Buffer).toString('base64');

  const out1 = mkdtempSync(join(tmpdir(), 'aftertaste-ota-1-'));
  const out2 = mkdtempSync(join(tmpdir(), 'aftertaste-ota-2-'));
  try {
    const res1 = buildUiOtaBundle({
      rootDir,
      outDir: out1,
      uiVersion: 1,
      privateKeyPem,
      publicKeySpkiB64,
      repo: 'skychaze/Aftertaste',
      notes: 'Refreshed icons',
      publishedAt: '2026-12-30T00:00:00.000Z',
    });
    const res2 = buildUiOtaBundle({
      rootDir,
      outDir: out2,
      uiVersion: 1,
      privateKeyPem,
      publicKeySpkiB64,
      repo: 'skychaze/Aftertaste',
      notes: 'Refreshed icons',
      publishedAt: '2026-12-30T00:00:00.000Z',
    });

    assert.equal(res1.fileCount, CORE_UI_FILES.length);
    assert.equal(res1.manifest.bundleSha256, res2.manifest.bundleSha256, 'ZIP output must be deterministic');
    assert.equal(res1.manifest.bundleSizeBytes, res2.manifest.bundleSizeBytes);
    assert.ok(verifyManifest(res1.manifest, publicKeySpkiB64));
    assert.equal(verifyManifest({ ...res1.manifest, uiVersion: 2 }, publicKeySpkiB64), false);
    assert.equal(verifyManifest({ ...res1.manifest, bundleUrl: `${res1.manifest.bundleUrl}?tampered` }, publicKeySpkiB64), false);

    const extracted = listZipEntries(readFileSync(res1.zipPath));
    assert.equal(extracted.size, CORE_UI_FILES.length);
    for (const file of CORE_UI_FILES) {
      assert.deepEqual(extracted.get(file.zipPath), readFileSync(join(rootDir, file.repoPath)));
    }
    assert.ok(canonicalManifestPayload(res1.manifest).startsWith('aftertaste-ui-ota-v1\n'));
  } finally {
    rmSync(out1, { recursive: true, force: true });
    rmSync(out2, { recursive: true, force: true });
  }
});

test('buildUiOtaBundle optionally packages scenes and rejects wrong signing key', () => {
  const { privateKey, publicKey } = generateKeyPairSync('ec', { namedCurve: 'prime256v1' });
  const privateKeyPem = privateKey.export({ type: 'pkcs8', format: 'pem' }).toString();
  const publicKeySpkiB64 = (publicKey.export({ type: 'spki', format: 'der' }) as Buffer).toString('base64');
  const out = mkdtempSync(join(tmpdir(), 'aftertaste-ota-scenes-'));
  try {
    const res = buildUiOtaBundle({
      rootDir,
      outDir: out,
      uiVersion: 2,
      privateKeyPem,
      publicKeySpkiB64,
      repo: 'skychaze/Aftertaste',
      includeScenes: true,
    });
    const extracted = listZipEntries(readFileSync(res.zipPath));
    assert.ok(extracted.has('aftertaste/scenes.json'));
    assert.ok(extracted.has('aftertaste/scenes/neon_rain.webp'));
    assert.ok(res.fileCount >= 40);

    // Signing with a key that does not match Kotlin's pinned public key must fail.
    assert.throws(() => buildUiOtaBundle({
      rootDir,
      outDir: out,
      uiVersion: 3,
      privateKeyPem,
      repo: 'skychaze/Aftertaste',
    }), /pinned public key/i);
  } finally {
    rmSync(out, { recursive: true, force: true });
  }
});

test('publish-ui-ota workflow enforces main, prerelease channel, and Android checks', () => {
  const workflow = parse(readFileSync(new URL('../workflows/publish-ui-ota.yml', import.meta.url), 'utf8'));
  const steps: Array<{ name: string; run?: string }> = workflow.jobs.publish.steps;
  const runText = steps.map(s => s.run ?? '').join('\n');
  assert.ok(runText.includes('refs/heads/main'), 'Must require main branch');
  assert.ok(runText.includes(':app:testDebugUnitTest :app:verifyRoborazziDebug :app:lintDebug'), 'Must run Android verification before publishing');
  assert.ok(runText.includes('--prerelease'), 'OTA channel must stay a prerelease so releases/latest is untouched');
  assert.ok(runText.includes('build-ui-ota'), 'Must build and sign via ota-ui.ts');
  const kotlin = readPinnedKotlinConstants(rootDir);
  assert.ok(kotlin.publicKeySpkiB64.length > 40);
});
