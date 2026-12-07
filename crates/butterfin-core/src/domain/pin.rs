use std::hint::black_box;

use uuid::Uuid;

use crate::domain::ButterfinError;

pub(crate) const PIN_LENGTH: usize = 4;
const PIN_PBKDF2_ITERATIONS: u32 = 50_000;
const PIN_DERIVED_KEY_LEN: usize = 32;
const SHA256_BLOCK_LEN: usize = 64;
const SHA256_DIGEST_LEN: usize = 32;

const SHA256_INIT: [u32; 8] = [
    0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19,
];

const SHA256_K: [u32; 64] = [
    0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
    0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
    0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
    0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
    0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
    0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
    0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
    0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2,
];

#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) struct StoredAccountPin {
    pub(crate) hash_hex: String,
    pub(crate) salt_hex: String,
}

pub(crate) fn is_valid_pin(pin: &str) -> bool {
    pin.len() == PIN_LENGTH && pin.bytes().all(|byte| byte.is_ascii_digit())
}

pub(crate) fn validate_pin(pin: &str) -> Result<(), ButterfinError> {
    if !is_valid_pin(pin) {
        return Err(ButterfinError::InvalidInput {
            reason: "PIN must be exactly 4 digits".into(),
        });
    }
    Ok(())
}

pub(crate) fn hash_pin(pin: &str) -> Result<StoredAccountPin, ButterfinError> {
    validate_pin(pin)?;
    let salt = *Uuid::new_v4().as_bytes();
    let mut derived = [0u8; PIN_DERIVED_KEY_LEN];
    pbkdf2_hmac_sha256(pin.as_bytes(), &salt, PIN_PBKDF2_ITERATIONS, &mut derived);
    Ok(StoredAccountPin {
        hash_hex: encode_hex(&derived),
        salt_hex: encode_hex(&salt),
    })
}

pub(crate) fn verify_pin(pin: &str, stored: &StoredAccountPin) -> bool {
    if !is_valid_pin(pin) {
        return false;
    }
    let Some(expected_hash) = decode_hex(&stored.hash_hex) else {
        return false;
    };
    let Some(salt) = decode_hex(&stored.salt_hex) else {
        return false;
    };
    if expected_hash.len() != PIN_DERIVED_KEY_LEN || salt.is_empty() {
        return false;
    }
    let mut derived = [0u8; PIN_DERIVED_KEY_LEN];
    pbkdf2_hmac_sha256(pin.as_bytes(), &salt, PIN_PBKDF2_ITERATIONS, &mut derived);
    constant_time_eq(&derived, &expected_hash)
}

pub(crate) fn constant_time_eq(left: &[u8], right: &[u8]) -> bool {
    if left.len() != right.len() {
        return false;
    }
    let mut diff = 0u8;
    for (&lhs, &rhs) in left.iter().zip(right.iter()) {
        diff |= lhs ^ rhs;
    }
    black_box(diff) == 0
}

#[derive(Clone)]
struct Sha256 {
    state: [u32; 8],
    buffer: [u8; SHA256_BLOCK_LEN],
    buffer_len: usize,
    total_bytes: u64,
}

impl Sha256 {
    fn new() -> Self {
        Self {
            state: SHA256_INIT,
            buffer: [0u8; SHA256_BLOCK_LEN],
            buffer_len: 0,
            total_bytes: 0,
        }
    }

    fn digest(data: &[u8]) -> [u8; SHA256_DIGEST_LEN] {
        let mut hasher = Self::new();
        hasher.update(data);
        hasher.finalize()
    }

    fn update(&mut self, mut data: &[u8]) {
        self.total_bytes = self.total_bytes.wrapping_add(data.len() as u64);

        if self.buffer_len > 0 {
            let needed = SHA256_BLOCK_LEN - self.buffer_len;
            if data.len() < needed {
                self.buffer[self.buffer_len..self.buffer_len + data.len()].copy_from_slice(data);
                self.buffer_len += data.len();
                return;
            }
            self.buffer[self.buffer_len..SHA256_BLOCK_LEN].copy_from_slice(&data[..needed]);
            let block = self.buffer;
            compress(&mut self.state, &block);
            self.buffer_len = 0;
            data = &data[needed..];
        }

        let (blocks, remainder) = data.as_chunks::<SHA256_BLOCK_LEN>();
        for block in blocks {
            compress(&mut self.state, block);
        }

        if !remainder.is_empty() {
            self.buffer[..remainder.len()].copy_from_slice(remainder);
            self.buffer_len = remainder.len();
        }
    }

    fn finalize(mut self) -> [u8; SHA256_DIGEST_LEN] {
        let bit_len = (self.total_bytes as u128).wrapping_mul(8) as u64;
        self.buffer[self.buffer_len] = 0x80;
        self.buffer_len += 1;

        if self.buffer_len > 56 {
            self.buffer[self.buffer_len..SHA256_BLOCK_LEN].fill(0);
            let block = self.buffer;
            compress(&mut self.state, &block);
            self.buffer.fill(0);
        } else {
            self.buffer[self.buffer_len..56].fill(0);
        }

        self.buffer[56..SHA256_BLOCK_LEN].copy_from_slice(&bit_len.to_be_bytes());
        let block = self.buffer;
        compress(&mut self.state, &block);

        let mut out = [0u8; SHA256_DIGEST_LEN];
        for (index, word) in self.state.iter().enumerate() {
            out[index * 4..(index + 1) * 4].copy_from_slice(&word.to_be_bytes());
        }
        out
    }
}

fn compress(state: &mut [u32; 8], block: &[u8; SHA256_BLOCK_LEN]) {
    let mut w = [0u32; 64];
    for (index, &word_bytes) in block.as_chunks::<4>().0.iter().enumerate() {
        w[index] = u32::from_be_bytes(word_bytes);
    }
    for index in 16..64 {
        let s0 =
            w[index - 15].rotate_right(7) ^ w[index - 15].rotate_right(18) ^ (w[index - 15] >> 3);
        let s1 =
            w[index - 2].rotate_right(17) ^ w[index - 2].rotate_right(19) ^ (w[index - 2] >> 10);
        w[index] = w[index - 16]
            .wrapping_add(s0)
            .wrapping_add(w[index - 7])
            .wrapping_add(s1);
    }

    let [mut a, mut b, mut c, mut d, mut e, mut f, mut g, mut h] = *state;

    for index in 0..64 {
        let s1 = e.rotate_right(6) ^ e.rotate_right(11) ^ e.rotate_right(25);
        let ch = (e & f) ^ ((!e) & g);
        let temp1 = h
            .wrapping_add(s1)
            .wrapping_add(ch)
            .wrapping_add(SHA256_K[index])
            .wrapping_add(w[index]);
        let s0 = a.rotate_right(2) ^ a.rotate_right(13) ^ a.rotate_right(22);
        let maj = (a & b) ^ (a & c) ^ (b & c);
        let temp2 = s0.wrapping_add(maj);

        h = g;
        g = f;
        f = e;
        e = d.wrapping_add(temp1);
        d = c;
        c = b;
        b = a;
        a = temp1.wrapping_add(temp2);
    }

    state[0] = state[0].wrapping_add(a);
    state[1] = state[1].wrapping_add(b);
    state[2] = state[2].wrapping_add(c);
    state[3] = state[3].wrapping_add(d);
    state[4] = state[4].wrapping_add(e);
    state[5] = state[5].wrapping_add(f);
    state[6] = state[6].wrapping_add(g);
    state[7] = state[7].wrapping_add(h);
}

struct HmacSha256 {
    inner_base: Sha256,
    outer_base: Sha256,
}

impl HmacSha256 {
    fn new(key: &[u8]) -> Self {
        let mut key_block = [0u8; SHA256_BLOCK_LEN];
        if key.len() > SHA256_BLOCK_LEN {
            let hashed = Sha256::digest(key);
            key_block[..SHA256_DIGEST_LEN].copy_from_slice(&hashed);
        } else {
            key_block[..key.len()].copy_from_slice(key);
        }

        let mut ipad = [0u8; SHA256_BLOCK_LEN];
        let mut opad = [0u8; SHA256_BLOCK_LEN];
        for index in 0..SHA256_BLOCK_LEN {
            ipad[index] = key_block[index] ^ 0x36;
            opad[index] = key_block[index] ^ 0x5c;
        }

        let mut inner_base = Sha256::new();
        inner_base.update(&ipad);
        let mut outer_base = Sha256::new();
        outer_base.update(&opad);

        Self {
            inner_base,
            outer_base,
        }
    }

    fn mac(&self, data: &[u8]) -> [u8; SHA256_DIGEST_LEN] {
        let mut inner = self.inner_base.clone();
        inner.update(data);
        let inner_digest = inner.finalize();

        let mut outer = self.outer_base.clone();
        outer.update(&inner_digest);
        outer.finalize()
    }

    fn mac_two(&self, first: &[u8], second: &[u8]) -> [u8; SHA256_DIGEST_LEN] {
        let mut inner = self.inner_base.clone();
        inner.update(first);
        inner.update(second);
        let inner_digest = inner.finalize();

        let mut outer = self.outer_base.clone();
        outer.update(&inner_digest);
        outer.finalize()
    }
}

fn pbkdf2_hmac_sha256(password: &[u8], salt: &[u8], iterations: u32, output: &mut [u8]) {
    if output.is_empty() || iterations == 0 {
        return;
    }
    let hmac = HmacSha256::new(password);
    for (chunk_idx, out_chunk) in output.chunks_mut(SHA256_DIGEST_LEN).enumerate() {
        let block_index = (chunk_idx as u32).saturating_add(1);
        let mut u = hmac.mac_two(salt, &block_index.to_be_bytes());
        let mut acc = u;
        for _ in 1..iterations {
            u = hmac.mac(&u);
            for (acc_byte, u_byte) in acc.iter_mut().zip(u.iter()) {
                *acc_byte ^= *u_byte;
            }
        }
        out_chunk.copy_from_slice(&acc[..out_chunk.len()]);
    }
}

fn encode_hex(bytes: &[u8]) -> String {
    const HEX: &[u8; 16] = b"0123456789abcdef";
    let mut out = String::with_capacity(bytes.len() * 2);
    for &byte in bytes {
        out.push(HEX[(byte >> 4) as usize] as char);
        out.push(HEX[(byte & 0x0f) as usize] as char);
    }
    out
}

fn decode_hex(raw: &str) -> Option<Vec<u8>> {
    let bytes = raw.as_bytes();
    if bytes.is_empty() || !bytes.len().is_multiple_of(2) {
        return None;
    }
    let mut out = Vec::with_capacity(bytes.len() / 2);
    for &[high_byte, low_byte] in bytes.as_chunks::<2>().0 {
        let high = hex_nibble(high_byte)?;
        let low = hex_nibble(low_byte)?;
        out.push((high << 4) | low);
    }
    Some(out)
}

fn hex_nibble(byte: u8) -> Option<u8> {
    match byte {
        b'0'..=b'9' => Some(byte - b'0'),
        b'a'..=b'f' => Some(byte - b'a' + 10),
        b'A'..=b'F' => Some(byte - b'A' + 10),
        _ => None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn sha256_matches_fips_180_4_vectors() {
        assert_eq!(
            encode_hex(&Sha256::digest(b"")),
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
        );
        assert_eq!(
            encode_hex(&Sha256::digest(b"abc")),
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        );
        assert_eq!(
            encode_hex(&Sha256::digest(
                b"abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq"
            )),
            "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1"
        );
    }

    #[test]
    fn hmac_sha256_matches_rfc_4231_vectors() {
        let case2 = HmacSha256::new(b"Jefe").mac(b"what do ya want for nothing?");
        assert_eq!(
            encode_hex(&case2),
            "5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843"
        );

        let long_key = [0xaa; 131];
        let case6 = HmacSha256::new(&long_key)
            .mac(b"Test Using Larger Than Block-Size Key - Hash Key First");
        assert_eq!(
            encode_hex(&case6),
            "60e431591ee0b67f0d8a26aacbf5b77f8e0bc6213728c5140546040f0ee37f54"
        );
    }

    #[test]
    fn pbkdf2_hmac_sha256_matches_rfc_vectors() {
        let mut dk32 = [0u8; 32];
        pbkdf2_hmac_sha256(b"password", b"salt", 1, &mut dk32);
        assert_eq!(
            encode_hex(&dk32),
            "120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b"
        );

        pbkdf2_hmac_sha256(b"password", b"salt", 2, &mut dk32);
        assert_eq!(
            encode_hex(&dk32),
            "ae4d0c95af6b46d32d0adff928f06dd02a303f8ef3c251dfd6e2d85a95474c43"
        );

        pbkdf2_hmac_sha256(b"password", b"salt", 4096, &mut dk32);
        assert_eq!(
            encode_hex(&dk32),
            "c5e478d59288c841aa530db6845c4c8d962893a001ce4e11a4963873aa98134a"
        );

        let mut dk40 = [0u8; 40];
        pbkdf2_hmac_sha256(
            b"passwordPASSWORDpassword",
            b"saltSALTsaltSALTsaltSALTsaltSALTsalt",
            4096,
            &mut dk40,
        );
        assert_eq!(
            encode_hex(&dk40),
            "348c89dbcbd32b2f32d814b8116e84cf2b17347ebc1800181c4e2a1fb8dd53e1c635518c7dac47e9"
        );
    }

    #[test]
    fn validates_hashes_and_verifies_four_digit_pins() {
        for invalid in ["", "123", "12345", "12a4", " 123", "123 ", "١٢٣٤"] {
            assert!(!is_valid_pin(invalid));
            assert!(matches!(
                validate_pin(invalid),
                Err(ButterfinError::InvalidInput { .. })
            ));
        }

        let first = hash_pin("0429").unwrap();
        let second = hash_pin("0429").unwrap();
        assert_ne!(first.salt_hex, second.salt_hex);
        assert_ne!(first.hash_hex, second.hash_hex);
        assert_ne!(first.hash_hex, "0429");
        assert_ne!(first.salt_hex, "0429");
        assert_eq!(first.salt_hex.len(), 32);
        assert_eq!(first.hash_hex.len(), 64);

        assert!(verify_pin("0429", &first));
        assert!(verify_pin("0429", &second));
        assert!(!verify_pin("0428", &first));
        assert!(!verify_pin("429", &first));

        assert!(!verify_pin(
            "0429",
            &StoredAccountPin {
                hash_hex: "not-hex".into(),
                salt_hex: first.salt_hex.clone(),
            }
        ));
        assert!(constant_time_eq(b"same", b"same"));
        assert!(!constant_time_eq(b"same", b"diff"));
        assert!(!constant_time_eq(b"short", b"longer"));
    }
}
