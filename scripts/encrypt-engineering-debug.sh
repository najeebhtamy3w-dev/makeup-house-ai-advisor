#!/usr/bin/env bash
# Encrypt an EXISTING engineering Debug key for an owner-held public recipient.
# The owner's private recipient key is never an input to this runner/script.
set -euo pipefail
umask 077
python3 - "$@" <<'PY'
from pathlib import Path
import argparse,datetime,hashlib,json,os,re,stat,subprocess,sys,tempfile

class BackupError(Exception): pass

def command(args):
 try:
  return subprocess.run(args,check=True,stdout=subprocess.PIPE,stderr=subprocess.DEVNULL,timeout=30).stdout
 except (OSError,subprocess.SubprocessError):
  raise BackupError('BACKUP_TOOL_OPERATION_FAILED') from None

def digest(path):
 with path.open('rb') as source:return hashlib.file_digest(source,'sha256').hexdigest()

def main():
 parser=argparse.ArgumentParser(description='Ciphertext-only backup of the existing pinned engineering identity')
 parser.add_argument('--keystore',required=True,type=Path)
 parser.add_argument('--certificate-pin',required=True,type=Path)
 parser.add_argument('--recipient-public-cert',required=True,type=Path)
 parser.add_argument('--expected-recipient-sha256')
 parser.add_argument('--output-directory',required=True,type=Path)
 parser.add_argument('--keytool',default='keytool')
 parser.add_argument('--openssl',default='openssl')
 args=parser.parse_args()
 key,pin,recipient,out=args.keystore,args.certificate_pin,args.recipient_public_cert,args.output_directory
 if key.is_symlink() or not key.is_file():raise BackupError('ENGINEERING_DEBUG_KEY_REQUIRED_NO_REGENERATION')
 before=key.stat()
 if not 0<before.st_size<=49152:raise BackupError('ENGINEERING_DEBUG_KEY_SIZE_INVALID')
 if stat.S_IMODE(before.st_mode)&0o077:raise BackupError('ENGINEERING_DEBUG_KEY_PERMISSIONS_NOT_PRIVATE')
 if pin.is_symlink() or not pin.is_file() or pin.stat().st_size>128:raise BackupError('ENGINEERING_DEBUG_PUBLIC_PIN_REQUIRED')
 try:expected=pin.read_text(encoding='ascii').strip()
 except (OSError,UnicodeError):raise BackupError('ENGINEERING_DEBUG_PUBLIC_PIN_INVALID') from None
 if not re.fullmatch(r'[0-9a-f]{64}',expected):raise BackupError('ENGINEERING_DEBUG_PUBLIC_PIN_INVALID')
 if recipient.is_symlink() or not recipient.is_file() or not 0<recipient.stat().st_size<=16384:
  raise BackupError('OWNER_PUBLIC_RECIPIENT_REQUIRED')
 try:public_pem=recipient.read_text(encoding='ascii')
 except (OSError,UnicodeError):raise BackupError('OWNER_PUBLIC_RECIPIENT_INVALID') from None
 if 'PRIVATE KEY' in public_pem or not re.fullmatch(r'\s*-----BEGIN CERTIFICATE-----\r?\n[A-Za-z0-9+/=\r\n]+-----END CERTIFICATE-----\s*',public_pem):
  raise BackupError('ONLY_ONE_PUBLIC_X509_CERTIFICATE_IS_ALLOWED')
 if out.is_symlink() or (out.exists() and (not out.is_dir() or any(out.iterdir()))):
  raise BackupError('BACKUP_OUTPUT_MUST_BE_NEW_OR_EMPTY')
 openssl=args.openssl
 with tempfile.TemporaryDirectory(prefix='mh-engineering-public-backup-') as raw:
  temp=Path(raw)
  # Only public certificate data and ciphertext are written in this directory.
  normalized=temp/'recipient-public.pem';normalized.write_text(public_pem,encoding='ascii')
  details=command([openssl,'x509','-in',str(normalized),'-text','-noout']).decode('utf-8')
  if not re.search(r'Public Key Algorithm:\s*rsaEncryption\s*$',details,re.M):
   raise BackupError('RECIPIENT_MUST_HAVE_RSA_ENCRYPTION_KEY')
  bits=re.search(r'Public-Key:\s*\((\d+) bit\)',details)
  if not bits or int(bits.group(1))<3072:raise BackupError('RECIPIENT_RSA_KEY_TOO_SMALL')
  command([openssl,'x509','-in',str(normalized),'-checkend','0','-noout'])
  recipient_der=command([openssl,'x509','-in',str(normalized),'-outform','DER'])
  recipient_sha=hashlib.sha256(recipient_der).hexdigest()
  if args.expected_recipient_sha256:
   if not re.fullmatch(r'[0-9a-f]{64}',args.expected_recipient_sha256) or recipient_sha!=args.expected_recipient_sha256:
    raise BackupError('OWNER_PUBLIC_RECIPIENT_FINGERPRINT_MISMATCH')
  key_der=command([args.keytool,'-exportcert','-alias','androiddebugkey','-storepass','android','-keystore',str(key)])
  key_sha=hashlib.sha256(key_der).hexdigest()
  if key_sha!=expected:raise BackupError('ENGINEERING_DEBUG_CERTIFICATE_PIN_MISMATCH')
  # A certificate-only container is not a recoverable signing-key backup. Prove
  # possession with a temporary public CSR; do not modify or upload the keystore.
  possession=temp/'engineering-possession-public.csr'
  command([args.keytool,'-certreq','-alias','androiddebugkey','-storepass','android','-keypass','android','-keystore',str(key),'-file',str(possession)])
  verified=subprocess.run([openssl,'req','-in',str(possession),'-verify','-noout'],
                          stdout=subprocess.PIPE,stderr=subprocess.PIPE,timeout=30)
  if verified.returncode!=0 or not re.search(rb'(?:Certificate request self-signature )?verify OK\b',verified.stdout+verified.stderr):
   raise BackupError('ENGINEERING_DEBUG_PRIVATE_KEY_SIGNATURE_INVALID')
  key_certificate=temp/'engineering-public.der';key_certificate.write_bytes(key_der)
  key_public=temp/'engineering-public.pem';key_public.write_bytes(command([openssl,'x509','-inform','DER','-in',str(key_certificate),'-pubkey','-noout']))
  owner_public=temp/'owner-public.pem';owner_public.write_bytes(command([openssl,'x509','-in',str(normalized),'-pubkey','-noout']))
  key_spki=command([openssl,'pkey','-pubin','-in',str(key_public),'-outform','DER'])
  owner_spki=command([openssl,'pkey','-pubin','-in',str(owner_public),'-outform','DER'])
  possession_public=temp/'engineering-possession-public.pem';possession_public.write_bytes(command([openssl,'req','-in',str(possession),'-pubkey','-noout']))
  if command([openssl,'pkey','-pubin','-in',str(possession_public),'-outform','DER'])!=key_spki:
   raise BackupError('ENGINEERING_DEBUG_PRIVATE_KEY_PROOF_MISMATCH')
  if key_spki==owner_spki:raise BackupError('BACKUP_RECIPIENT_MUST_BE_INDEPENDENT_OF_DEBUG_KEY')
  plaintext_sha=digest(key)
  ciphertext=temp/'engineering-debug-backup.cms'
  command([openssl,'cms','-encrypt','-binary','-aes-256-gcm','-in',str(key),'-out',str(ciphertext),'-outform','DER',
           '-recip',str(normalized),'-keyopt','rsa_padding_mode:oaep','-keyopt','rsa_oaep_md:sha256','-keyopt','rsa_mgf1_md:sha256'])
  structure=command([openssl,'cms','-cmsout','-print','-inform','DER','-in',str(ciphertext)]).decode('utf-8')
  if not ('id-smime-ct-authEnvelopedData' in structure and 'rsaesOaep' in structure and
          'aes-256-gcm' in structure and len(re.findall(r'OBJECT\s*:\s*sha256\b',structure))>=2):
   raise BackupError('BACKUP_CRYPTOGRAPHIC_ALGORITHMS_NOT_VERIFIED')
  after=key.stat()
  if (before.st_dev,before.st_ino,before.st_size,before.st_mtime_ns)!=(after.st_dev,after.st_ino,after.st_size,after.st_mtime_ns) or digest(key)!=plaintext_sha:
   raise BackupError('ENGINEERING_DEBUG_KEY_CHANGED_DURING_BACKUP')
  out.mkdir(mode=0o700,parents=True,exist_ok=True)
  destination=out/'MAKEUP_HOUSE_ENGINEERING_DEBUG_BACKUP.cms'
  # Exclusive installation never replaces an earlier backup; only ciphertext is copied.
  with destination.open('xb') as target, ciphertext.open('rb') as source:
   for chunk in iter(lambda:source.read(65536),b''):target.write(chunk)
   target.flush();os.fsync(target.fileno())
  manifest={'status':'ENCRYPTED_BACKUP_CREATED_OWNER_DECRYPTION_NOT_YET_TESTED','version':1,
            'utc':datetime.datetime.now(datetime.timezone.utc).isoformat(),'scope':'ENGINEERING_DEBUG_ONLY_NOT_PRODUCTION',
            'engineering_certificate_sha256':key_sha,'recipient_certificate_sha256':recipient_sha,
            'recipient_rsa_bits':int(bits.group(1)),'ciphertext_file':destination.name,
            'ciphertext_sha256':digest(destination),'ciphertext_bytes':destination.stat().st_size,
            'plaintext_keystore_sha256':plaintext_sha,'plaintext_keystore_bytes':before.st_size,
            'content_encryption':'AES-256-GCM','key_transport':'RSA-OAEP','oaep_digest':'SHA-256','mgf1_digest':'SHA-256',
            'container':'OpenSSL CMS AuthEnvelopedData DER','openssl_version':command([openssl,'version']).decode().strip(),
            'private_recipient_key_received':False,'plaintext_key_uploaded':False,'key_regenerated':False,
            'engineering_private_key_possession_check':'CSR_SIGNATURE_VERIFIED','cache_eviction_restore_on_actual_identity':'NOT_TESTED','android_update_installation':'NOT_TESTED',
            'ci_run':os.environ.get('GITHUB_RUN_ID'),'source_commit':os.environ.get('GITHUB_SHA')}
  with (out/'BACKUP_MANIFEST.json').open('x',encoding='utf-8') as target:json.dump(manifest,target,indent=2);target.write('\n')
  print(json.dumps({'status':manifest['status'],'engineering_certificate_sha256':key_sha,'recipient_certificate_sha256':recipient_sha,'ciphertext_sha256':manifest['ciphertext_sha256'],'plaintext_key_uploaded':False},sort_keys=True))
 return 0

try:
 sys.exit(main())
except BackupError as error:
 sys.stderr.write(json.dumps({'status':'FAILED','error':str(error),'plaintext_key_uploaded':False})+'\n');sys.exit(1)
except (OSError,UnicodeError):
 sys.stderr.write(json.dumps({'status':'FAILED','error':'BACKUP_IO_FAILED','plaintext_key_uploaded':False})+'\n');sys.exit(1)
PY
