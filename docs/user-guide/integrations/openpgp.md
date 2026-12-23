# OpenPGP

Escale can keep your OpenPGP keys and use them for other apps, as OpenKeychain does. Mail apps that
know OpenKeychain's interface, such as K-9 Mail, can then encrypt, sign and decrypt with Escale. It is
off until you turn it on under Settings > Integrations > OpenPGP.

## Your key

- **New key** makes one for your name and mail address, protected by a passphrase. It does not expire.
- **From a file** or **From the clipboard** adds a key you already have. A secret key asks for its
  passphrase, or for a new one if it has none.

Escale remembers the passphrase, encrypted by the phone. It can be used for ten minutes after you
unlock the phone; after that, Escale asks for your fingerprint or PIN. Before Android 11 it asks for
the passphrase instead.

**Save a backup of your key.** Keys are not part of Escale's own backup. Open the key and tap **Save a
backup**: the file holds the secret key, still under its passphrase. Without the file or the
passphrase, nobody can recover the key.

## Keys of other people

Add them from a file, the clipboard or a search. The search asks the mail provider of the address and
keys.openpgp.org, which then learn that you looked for it. Escale never searches by itself.

Mail apps may also pass on keys that came with a mail (Autocrypt). They are listed apart.

A key from any of these places could be a false one. Compare its fingerprint with the owner, in person
or on a call, then switch on **Checked** on the page of the key.

## Apps

An app asks once before it can use your keys. Tap it under **Allowed apps** to take that back.

## Files

With OpenPGP on, Escale also opens `.asc`, `.gpg` and `.pgp` files: it adds the keys in them, or
decrypts them and shows who signed. Share a file or text with **OpenPGP** to encrypt it.
