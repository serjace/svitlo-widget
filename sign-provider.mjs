import {readFileSync,writeFileSync} from 'node:fs';
import {sign} from 'node:crypto';
const source = JSON.parse(readFileSync('providers.source.json','utf8'));
const bytes = Buffer.from(JSON.stringify(source));
const signature = sign('SHA256',bytes,readFileSync('keystore/provider-local.pem'));
writeFileSync('providers.json',JSON.stringify({
  payload:bytes.toString('base64'),signature:signature.toString('base64')
})+'\n');
