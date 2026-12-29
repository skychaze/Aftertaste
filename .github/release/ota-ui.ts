import { createHash, createPublicKey, sign as cryptoSign, verify as cryptoVerify } from 'node:crypto';
import { mkdirSync, readdirSync, readFileSync, statSync, writeFileSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { deflateRawSync } from 'node:zlib';

export interface UiOtaConfig {
  bridgeVersion: number;
  minNativeVersionCode: number;
}

export interface UiOtaManifestPayload {
  schemaVersion: number;
  uiVersion: number;
  minNativeVersionCode: number;
  sourceVersionCode: number;
  bridgeVersion: number;
  bundleSha256: string;
  bundleSizeBytes: number;
  bundleUrl: string;
  publishedAt: string;
  notes?: string;
}

export interface SignedUiOtaManifest extends UiOtaManifestPayload {
  signature: string;
}

export const CORE_UI_FILES = [
  { zipPath: 'midnight/index.html', repoPath: 'app/src/main/assets/midnight/index.html' },
  { zipPath: 'midnight/main.js', repoPath: 'app/src/main/assets/midnight/main.js' },
  { zipPath: 'midnight/glass.js', repoPath: 'app/src/main/assets/midnight/glass.js' },
  { zipPath: 'midnight/style.css', repoPath: 'app/src/main/assets/midnight/style.css' },
] as const;

const CRC_TABLE = (() => {
  const table = new Uint32Array(256);
  for (let i = 0; i < 256; i++) {
    let c = i;
    for (let j = 0; j < 8; j++) {
      c = (c & 1) ? (0xedb88320 ^ (c >>> 1)) : (c >>> 1);
    }
    table[i] = c >>> 0;
  }
  return table;
})();

function crc32(data: Buffer): number {
  let c = 0xffffffff;
  for (let i = 0; i < data.length; i++) {
    c = CRC_TABLE[(c ^ data[i]) & 0xff] ^ (c >>> 8);
  }
  return (c ^ 0xffffffff) >>> 0;
}

/** Deterministic PKZIP builder (deflate) compatible with Android's ZipInputStream. */
export function createDeterministicZip(entries: Array<{ name: string; data: Buffer }>): Buffer {
  const sorted = [...entries].sort((a, b) => a.name.localeCompare(b.name));
  const localParts: Buffer[] = [];
  const centralParts: Buffer[] = [];
  let offset = 0;

  for (const entry of sorted) {
    const nameBytes = Buffer.from(entry.name, 'utf8');
    const compressed = deflateRawSync(entry.data, { level: 9 });
    const checksum = crc32(entry.data);

    const localHeader = Buffer.alloc(30);
    localHeader.writeUInt32LE(0x04034b50, 0); // local file header signature
    localHeader.writeUInt16LE(20, 4);         // version needed (2.0)
    localHeader.writeUInt16LE(0x0800, 6);     // UTF-8 filename flag
    localHeader.writeUInt16LE(8, 8);          // compression method: deflate
    localHeader.writeUInt16LE(0, 10);         // mod time (deterministic)
    localHeader.writeUInt16LE(0x21, 12);      // mod date (1980-01-01)
    localHeader.writeUInt32LE(checksum, 14);
    localHeader.writeUInt32LE(compressed.length, 18);
    localHeader.writeUInt32LE(entry.data.length, 22);
    localHeader.writeUInt16LE(nameBytes.length, 26);
    localHeader.writeUInt16LE(0, 28);         // extra length

    localParts.push(localHeader, nameBytes, compressed);

    const centralHeader = Buffer.alloc(46);
    centralHeader.writeUInt32LE(0x02014b50, 0); // central dir signature
    centralHeader.writeUInt16LE(20, 4);         // version made by
    centralHeader.writeUInt16LE(20, 6);         // version needed
    centralHeader.writeUInt16LE(0x0800, 8);     // UTF-8 flag
    centralHeader.writeUInt16LE(8, 10);         // deflate
    centralHeader.writeUInt16LE(0, 12);         // mod time
    centralHeader.writeUInt16LE(0x21, 14);      // mod date
    centralHeader.writeUInt32LE(checksum, 16);
    centralHeader.writeUInt32LE(compressed.length, 20);
    centralHeader.writeUInt32LE(entry.data.length, 24);
    centralHeader.writeUInt16LE(nameBytes.length, 28);
    centralHeader.writeUInt16LE(0, 30);         // extra length
    centralHeader.writeUInt16LE(0, 32);         // comment length
    centralHeader.writeUInt16LE(0, 34);         // disk start
    centralHeader.writeUInt16LE(0, 36);         // internal attrs
    centralHeader.writeUInt32LE(0, 38);         // external attrs
    centralHeader.writeUInt32LE(offset, 42);    // local header offset

    centralParts.push(centralHeader, nameBytes);
    offset += localHeader.length + nameBytes.length + compressed.length;
  }

  const centralDir = Buffer.concat(centralParts);
  const eocd = Buffer.alloc(22);
  eocd.writeUInt32LE(0x06054b50, 0);
  eocd.writeUInt16LE(0, 4);
  eocd.writeUInt16LE(0, 6);
  eocd.writeUInt16LE(sorted.length, 8);
  eocd.writeUInt16LE(sorted.length, 10);
  eocd.writeUInt32LE(centralDir.length, 12);
  eocd.writeUInt32LE(offset, 16);
  eocd.writeUInt16LE(0, 20);

  return Buffer.concat([...localParts, centralDir, eocd]);
}

export function canonicalManifestPayload(manifest: UiOtaManifestPayload): string {
  return [
    'aftertaste-ui-ota-v1',
    `uiVersion=${manifest.uiVersion}`,
    `minNativeVersionCode=${manifest.minNativeVersionCode}`,
    `sourceVersionCode=${manifest.sourceVersionCode}`,
    `bridgeVersion=${manifest.bridgeVersion}`,
    `bundleSha256=${manifest.bundleSha256}`,
    `bundleSizeBytes=${manifest.bundleSizeBytes}`,
    `bundleUrl=${manifest.bundleUrl}`,
  ].join('\n');
}

export function signManifest(manifest: UiOtaManifestPayload, privateKeyPem: string): SignedUiOtaManifest {
  const payload = Buffer.from(canonicalManifestPayload(manifest), 'utf8');
  const signature = cryptoSign('sha256', payload, privateKeyPem).toString('base64');
  return { ...manifest, signature };
}

export function verifyManifest(manifest: SignedUiOtaManifest, publicKeySpkiB64: string): boolean {
  const key = createPublicKey({
    key: Buffer.from(publicKeySpkiB64, 'base64'),
    format: 'der',
    type: 'spki',
  });
  const payload = Buffer.from(canonicalManifestPayload(manifest), 'utf8');
  return cryptoVerify('sha256', payload, key, Buffer.from(manifest.signature, 'base64'));
}

export function readPinnedKotlinConstants(rootDir: string): {
  bridgeVersion: number;
  publicKeySpkiB64: string;
} {
  const managerSource = readFileSync(
    join(rootDir, 'app/src/main/java/com/example/update/UiBundleManager.kt'),
    'utf8',
  );
  const manifestSource = readFileSync(
    join(rootDir, 'app/src/main/java/com/example/update/UiOtaManifest.kt'),
    'utf8',
  );
  const bridgeMatch = managerSource.match(/const val NATIVE_BRIDGE_VERSION\s*=\s*(\d+)/);
  if (!bridgeMatch) {
    throw new Error('Could not find NATIVE_BRIDGE_VERSION in UiBundleManager.kt');
  }
  const keyMatch = manifestSource.match(/const val DEFAULT_PUBLIC_KEY_SPKI_B64\s*=\s*"([^"]+)"/);
  if (!keyMatch) {
    throw new Error('Could not find DEFAULT_PUBLIC_KEY_SPKI_B64 in UiOtaManifest.kt');
  }
  return {
    bridgeVersion: Number(bridgeMatch[1]),
    publicKeySpkiB64: keyMatch[1],
  };
}

export function parseVersionCode(versionText: string): number {
  const trimmed = versionText.trim();
  if (!/^(0|[1-9]\d{0,2})\.(0|[1-9]\d{0,2})\.(0|[1-9]\d{0,2})$/.test(trimmed)) {
    throw new Error(`Invalid version.txt value: ${trimmed}`);
  }
  return trimmed.split('.').reduce((acc, part) => acc * 1000 + Number(part), 0);
}

export interface BuildUiOtaOptions {
  rootDir: string;
  outDir: string;
  uiVersion: number;
  privateKeyPem: string;
  publicKeySpkiB64?: string;
  repo: string;
  tag?: string;
  includeScenes?: boolean;
  notes?: string;
  publishedAt?: string;
}

export function buildUiOtaBundle(options: BuildUiOtaOptions): {
  zipFileName: string;
  zipPath: string;
  manifestPath: string;
  manifest: SignedUiOtaManifest;
  fileCount: number;
} {
  const {
    rootDir,
    outDir,
    uiVersion,
    privateKeyPem,
    repo,
    tag = 'ota-ui',
    includeScenes = false,
    notes,
    publishedAt = new Date().toISOString(),
  } = options;

  if (!Number.isInteger(uiVersion) || uiVersion <= 0) {
    throw new Error(`uiVersion must be a positive integer, got: ${uiVersion}`);
  }

  const config: UiOtaConfig = JSON.parse(readFileSync(join(rootDir, 'ui-ota.json'), 'utf8'));
  const sourceVersionCode = parseVersionCode(readFileSync(join(rootDir, 'version.txt'), 'utf8'));
  const kotlin = readPinnedKotlinConstants(rootDir);
  const expectedPublicKey = options.publicKeySpkiB64 ?? kotlin.publicKeySpkiB64;

  if (config.bridgeVersion !== kotlin.bridgeVersion) {
    throw new Error(
      `ui-ota.json bridgeVersion (${config.bridgeVersion}) does not match UiBundleManager.NATIVE_BRIDGE_VERSION (${kotlin.bridgeVersion})`,
    );
  }
  if (!Number.isInteger(config.minNativeVersionCode) || config.minNativeVersionCode <= 0) {
    throw new Error(`Invalid minNativeVersionCode in ui-ota.json: ${config.minNativeVersionCode}`);
  }
  if (config.minNativeVersionCode > sourceVersionCode) {
    throw new Error(
      `minNativeVersionCode (${config.minNativeVersionCode}) exceeds version.txt (${sourceVersionCode})`,
    );
  }

  const entries: Array<{ name: string; data: Buffer }> = [];
  for (const file of CORE_UI_FILES) {
    const absPath = join(rootDir, file.repoPath);
    const data = readFileSync(absPath);
    if (data.length === 0) {
      throw new Error(`Core UI file is empty: ${file.repoPath}`);
    }
    entries.push({ name: file.zipPath, data });
  }

  if (includeScenes) {
    const scenesJsonPath = join(rootDir, 'design/midnight-scenes/assets/aftertaste/scenes.json');
    entries.push({ name: 'aftertaste/scenes.json', data: readFileSync(scenesJsonPath) });
    const scenesDir = join(rootDir, 'design/midnight-scenes/assets/aftertaste/scenes');
    for (const fileName of readdirSync(scenesDir).sort()) {
      if (!/^[a-z0-9_]+\.webp$/.test(fileName)) continue;
      const full = join(scenesDir, fileName);
      if (statSync(full).isFile()) {
        entries.push({ name: `aftertaste/scenes/${fileName}`, data: readFileSync(full) });
      }
    }
  }

  const zipBytes = createDeterministicZip(entries);
  const zipFileName = `aftertaste-ui-v${uiVersion}.zip`;
  const bundleSha256 = createHash('sha256').update(zipBytes).digest('hex');
  const bundleUrl = `https://github.com/${repo}/releases/download/${tag}/${zipFileName}`;
  const trimmedNotes = notes?.trim();

  const unsigned: UiOtaManifestPayload = {
    schemaVersion: 1,
    uiVersion,
    minNativeVersionCode: config.minNativeVersionCode,
    sourceVersionCode,
    bridgeVersion: config.bridgeVersion,
    bundleSha256,
    bundleSizeBytes: zipBytes.length,
    bundleUrl,
    publishedAt,
    ...(trimmedNotes ? { notes: trimmedNotes.slice(0, 240) } : {}),
  };

  const manifest = signManifest(unsigned, privateKeyPem);
  if (!verifyManifest(manifest, expectedPublicKey)) {
    throw new Error(
      'Generated signature did not verify against the pinned public key in UiOtaManifest.kt. Check UI_OTA_PRIVATE_KEY_PEM.',
    );
  }

  mkdirSync(outDir, { recursive: true });
  const zipPath = join(outDir, zipFileName);
  const manifestPath = join(outDir, 'ui-manifest.json');
  writeFileSync(zipPath, zipBytes);
  writeFileSync(manifestPath, `${JSON.stringify(manifest, null, 2)}\n`, 'utf8');

  return {
    zipFileName,
    zipPath,
    manifestPath,
    manifest,
    fileCount: entries.length,
  };
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const rootDir = resolve(fileURLToPath(new URL('../../', import.meta.url)));
  const outDir = resolve(process.env.OUT_DIR ?? join(rootDir, 'build/ui-ota'));
  const uiVersion = Number(process.env.UI_VERSION ?? '');
  const privateKeyPem = process.env.UI_OTA_PRIVATE_KEY_PEM ?? '';
  const repo = process.env.GITHUB_REPOSITORY ?? '';
  const includeScenes = process.env.INCLUDE_SCENES === 'true';
  const notes = process.env.UI_OTA_NOTES;

  if (!privateKeyPem.trim()) {
    throw new Error('UI_OTA_PRIVATE_KEY_PEM is required');
  }
  if (!repo.includes('/')) {
    throw new Error('GITHUB_REPOSITORY (owner/repo) is required');
  }

  const result = buildUiOtaBundle({
    rootDir,
    outDir,
    uiVersion,
    privateKeyPem,
    repo,
    includeScenes,
    notes,
  });

  console.log(JSON.stringify({
    zipFileName: result.zipFileName,
    zipPath: result.zipPath,
    manifestPath: result.manifestPath,
    fileCount: result.fileCount,
    uiVersion: result.manifest.uiVersion,
    bundleSizeBytes: result.manifest.bundleSizeBytes,
    bundleSha256: result.manifest.bundleSha256,
    minNativeVersionCode: result.manifest.minNativeVersionCode,
    sourceVersionCode: result.manifest.sourceVersionCode,
    bridgeVersion: result.manifest.bridgeVersion,
  }, null, 2));
}
