# Server setup — from a new Contabo VPS to the first deployment

The tracking sheet for building Kora's production server, starting from nothing: a VPS and a
domain name bought at Contabo. Each step gives its **goal**, **what to do**, and **how to check**
it. Tick it once the check passes. The reasons behind the design are in
[deployment.md](./deployment.md) and ADR-012 to ADR-015.

**Where each action happens** — in every step title, and in front of every command:

| Tag | Where |
|---|---|
| **[PC]** | your Windows machine, in **PowerShell** |
| **[Server]** | the VPS, in an SSH session opened from your PC |
| **[Contabo]** | the Contabo customer panel, `my.contabo.com` |
| **[GitHub]** | the repository's settings on github.com |
| **[Brevo]**, **[Backblaze]** | those services' websites |

> **This repository is public.** No real value is written here — no IP, domain, password or key.
> Placeholders only; the real values go in your password manager, entry **Kora — production**.
>
> | Placeholder | What it is |
> |---|---|
> | `<SERVER_IP>` | the VPS's public IPv4 address |
> | `<DOMAIN>` | the domain bought at Contabo |
> | `<API_DOMAIN>` | the API's public name, `kora.<DOMAIN>` |
> | `<ADMIN_USER>` | your own login on the server |

| Phase | Goal | Status |
|---|---|---|
| [1. Reach the server](#1-reach-the-server) | log in and bring the system up to date | ☐ |
| [2. Lock the server](#2-lock-the-server) | only your key gets in; only 22, 80 and 443 answer | ☐ |
| [3. Docker](#3-docker) | the runtime of every Kora service | ☐ |
| [4. Kora on the server](#4-kora-on-the-server) | the code, the scripts and the production configuration | ☐ |
| [5. Domain and mail](#5-domain-and-mail) | the API has a name; Kora can send its one-time codes | ☐ |
| [6. Access for GitHub](#6-access-for-github) | GitHub can deploy, and do nothing else | ☐ |
| [7. GitHub settings](#7-github-settings) | `develop` and `main` protected | ☐ |
| [8. First deployment](#8-first-deployment) | `api/v0.3.0` in production, checked from outside | ☐ |
| [9. Backups](#9-backups) | the ledger survives the loss of the server | ☐ |
| [10. Point-in-time recovery](#10-point-in-time-recovery) | at most a minute lost; back to any instant of the last week | ☐ |
| [11. Monitoring](#11-monitoring) | the machine and each service watched from outside; an alert in Discord within minutes | ☐ |

---

## 1. Reach the server

### 1.1 [Contabo] Get the access details

**Goal.** Know the server's address and its first password, and check its system.

**Do.**

1. In the Contabo e-mail *Your login data*: the **IPv4 address** and the **root password** →
   password manager.
2. **[Contabo]** *Your services > VPS*: the operating system must be **Ubuntu 24.04**. If not:
   *Manage > Reinstall* with Ubuntu 24.04, and save the new root password.

**Check.** You hold an IP and a root password; the panel shows Ubuntu 24.04.

- [ ] Done

### 1.2 [PC] Create your SSH key

**Goal.** Log in with a key rather than a password: a key cannot be guessed. Passwords will be
refused in phase 2.

**Do.** Only if `C:\Users\<you>\.ssh\id_ed25519` does not exist yet:

**[PC]**

```powershell
ssh-keygen -t ed25519 -C "kora-admin"
```

Keep the default path; set a passphrase → password manager. Then print the public half — you will
paste it onto the server in 2.1:

**[PC]**

```powershell
Get-Content $HOME\.ssh\id_ed25519.pub
```

**Check.** One line starting with `ssh-ed25519`.

- [ ] Done

### 1.3 [PC → Server] First login, and updates

**Goal.** Reach the server once with the root password, and apply every security fix before
anything else.

**Do.**

**[PC]**

```powershell
ssh root@<SERVER_IP>
```

Answer `yes` to the fingerprint question, type the root password. You are now on the server:

**[Server]**

```bash
apt update && apt full-upgrade -y
reboot
```

Wait a minute, then log in again with the same `ssh root@<SERVER_IP>`.

**Check.** **[Server]** `apt list --upgradable` lists nothing.

- [ ] Done

---

## 2. Lock the server

### 2.1 [Server] Your own admin user

**Goal.** Stop working as `root`: your own user with `sudo`, logged in with your key. Root can
then be closed to SSH.

**Do.** Still logged in as root:

**[Server]**

```bash
adduser <ADMIN_USER>
usermod -aG sudo <ADMIN_USER>
install -d -m 700 -o <ADMIN_USER> -g <ADMIN_USER> /home/<ADMIN_USER>/.ssh
nano /home/<ADMIN_USER>/.ssh/authorized_keys
```

`adduser` asks for a password → password manager; `sudo` will ask for it. In `nano`, paste the
`ssh-ed25519 ...` line of step 1.2, then `Ctrl+O`, `Enter`, `Ctrl+X`. Then:

**[Server]**

```bash
chown <ADMIN_USER>:<ADMIN_USER> /home/<ADMIN_USER>/.ssh/authorized_keys
chmod 600 /home/<ADMIN_USER>/.ssh/authorized_keys
```

**Check.** Keep the root session open. In a **second** PowerShell window:

**[PC]**

```powershell
ssh <ADMIN_USER>@<SERVER_IP>
```

You log in with your key's passphrase, without the root password. Then **[Server]** `sudo -v`
accepts your user's password.

- [ ] Done

### 2.2 [Server] Keys only, no root

**Goal.** Close the two doors every attacker tries: passwords, and the `root` account.

**Do.** In the session of `<ADMIN_USER>`. Keep the root session open until the check passes: it is
your way back.

**[Server]**

```bash
sudo nano /etc/ssh/sshd_config.d/10-kora.conf
```

Write these three lines, save:

```
PermitRootLogin no
PasswordAuthentication no
KbdInteractiveAuthentication no
```

**[Server]**

```bash
sudo sshd -t && sudo systemctl reload ssh
```

**Check.** From a new PowerShell window:

**[PC]**

```powershell
ssh root@<SERVER_IP>
ssh <ADMIN_USER>@<SERVER_IP>
```

The first is refused; the second works. Locked out by mistake? **[Contabo]** the VPS's *VNC*
console still lets you in.

- [ ] Done

### 2.3 [Server] Firewall

**Goal.** Only SSH (22) and the API (80, 443) answer from the internet.

**Do.**

**[Server]**

```bash
sudo ufw default deny incoming
sudo ufw default allow outgoing
sudo ufw allow 22/tcp
sudo ufw allow 80/tcp
sudo ufw allow 443
sudo ufw enable
```

**Check.** **[Server]** `sudo ufw status` lists 22, 80 and 443; your SSH session is still alive.

- [ ] Done

### 2.4 [Server] Security updates on their own

**Goal.** Security fixes install every night without waiting for you.

**Do.**

**[Server]**

```bash
sudo apt install -y unattended-upgrades
sudo dpkg-reconfigure -plow unattended-upgrades
```

Answer **Yes**.

**Check.** **[Server]** `cat /etc/apt/apt.conf.d/20auto-upgrades` shows both lines at `"1"`.

- [ ] Done

---

## 3. Docker

### 3.1 [Server] Docker and Compose

**Goal.** Kora runs as containers — PostgreSQL, the application, Caddy — started together by
Docker Compose. Installed from Docker's own repository, more recent than Ubuntu's.

**Do.**

**[Server]**

```bash
sudo apt install -y ca-certificates curl
sudo install -m 0755 -d /etc/apt/keyrings
sudo curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/ubuntu $(. /etc/os-release && echo "$VERSION_CODENAME") stable" | sudo tee /etc/apt/sources.list.d/docker.list > /dev/null
sudo apt update
sudo apt install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
```

**Check.** **[Server]** `sudo docker run --rm hello-world` prints *Hello from Docker!*.

If `apt` ends with *Pending kernel upgrade!*, a newer Linux kernel was installed — by these
updates or by the nightly ones of 2.4. It loads only at boot: **[Server]** `sudo reboot`, log in
again, and `uname -r` shows the new version. Nothing restarts the server on its own, by design:
reboot at a quiet moment.

- [ ] Done

---

## 4. Kora on the server

### 4.1 [Server] The `kora-deploy` user and `/opt/kora`

**Goal.** One account owns Kora on the server and is the only one GitHub can reach. Kora lives
in `/opt/kora`, a copy of the repository: each deployment checks out the release's exact files
there.

**Do.**

**[Server]**

```bash
sudo adduser --disabled-password --gecos "" kora-deploy
sudo usermod -aG docker kora-deploy
sudo install -d -o kora-deploy -g kora-deploy -m 750 /opt/kora
sudo -u kora-deploy git clone https://github.com/Geekers-Joel237/kora-core.git /opt/kora
```

**Check.** **[Server]** `sudo -u kora-deploy git -C /opt/kora log --oneline -1` prints a commit.

- [ ] Done

### 4.2 [Server] The deployment and backup scripts

**Goal.** `kora-deploy` deploys a release, `kora-backup` backs up the database. Installed
outside the clone and owned by root: a release can never rewrite the script that deploys it.

**Do.**

**[Server]**

```bash
sudo install -o root -g root -m 755 /opt/kora/deploy/kora-deploy.sh /usr/local/bin/kora-deploy
sudo install -o root -g root -m 755 /opt/kora/deploy/kora-backup.sh /usr/local/bin/kora-backup
```

**Check.** **[Server]** `kora-deploy` answers `refused: expected 'deploy api/v...'`.

- [ ] Done

### 4.3 [Server] The production `.env`

**Goal.** Kora's production configuration, its secrets included, in one file that never leaves
the server and only `kora-deploy` can read. Each secret is generated on the server and copied
to the password manager at once.

**Do.**

**[Server]**

```bash
sudo -u kora-deploy cp /opt/kora/.env.example /opt/kora/.env
sudo chmod 600 /opt/kora/.env
openssl rand -hex 16
```

Run `openssl rand -hex 16` three times, and `openssl rand -base64 48` twice; save each value in the
password manager. Then edit the file — **[Server]** `sudo -u kora-deploy nano /opt/kora/.env`:

| Key | Value |
|---|---|
| `POSTGRES_PASSWORD`, `POSTGRES_MIGRATION_PASSWORD`, `POSTGRES_APP_PASSWORD` | the three `-hex` values, one each |
| `JWT_ACCESS_SECRET`, `JWT_REFRESH_SECRET` | the two `-base64` values — different, or Kora refuses to start |
| `PGADMIN_DEFAULT_PASSWORD` | any `-hex` value: unused in production, but it needs one |
| `KORA_DOMAIN` | `<API_DOMAIN>` |
| `MAIL_*` | filled in step 5.3 |
| all the others | left as they are |

**Check.** **[Server]**

```bash
sudo -u kora-deploy sh -c 'cd /opt/kora && echo KORA_IMAGE=check > release.env && docker compose --env-file .env --env-file release.env -f docker-compose.yml -f docker-compose.prod.yml config --quiet && rm release.env && echo valid'
```

It prints `valid`.

- [ ] Done

---

## 5. Domain and mail

### 5.1 [Contabo] Point the API's name at the server

**Goal.** `<API_DOMAIN>` leads to `<SERVER_IP>`: the mobile app calls that name, and Let's Encrypt
only issues the HTTPS certificate for a name pointing at the server.

**Do.** **[Contabo]** *DNS Zone Management*, zone `<DOMAIN>`, add a record:

| Type | Name | Value | TTL |
|---|---|---|---|
| `A` | `kora` | `<SERVER_IP>` | 300 |

Only this name points at the server. `<DOMAIN>` itself and `www` are left to the site of step
5.4: the money server answers on its own name, nothing else.

**Check.** **[PC]** `nslookup <API_DOMAIN> 1.1.1.1` answers `<SERVER_IP>` — within minutes, up to an
hour the first time. A browser on `https://<API_DOMAIN>` still shows nothing: nothing listens
until the first deployment, in phase 8.

- [ ] Done

### 5.2 [Brevo + Contabo] A mail relay

**Goal.** Kora sends a one-time code by mail at registration and login: without a relay, nobody
can log in. A relay keeps these mails out of spam folders, which a VPS sending on its own cannot.

**Do.**

1. **[Brevo]** `brevo.com`, create an account (free: 300 mails a day) → password manager.
2. **[Brevo]** *Senders, Domains & Dedicated IPs > Domains > Add a domain*: `<DOMAIN>`. Brevo
   lists DNS records — SPF, DKIM, DMARC, and a verification code.
3. **[Contabo]** *DNS Zone Management*, zone `<DOMAIN>`: add each of them exactly as shown.
4. **[Brevo]** *Verify*.
5. **[Brevo]** *SMTP & API > SMTP*: note the server and the login; generate an SMTP key →
   password manager.

**Check.** **[Brevo]** the domain is authenticated: SPF, DKIM and DMARC green.

- [ ] Done

### 5.3 [Server] Give Kora the relay

**Goal.** Kora's production profile reads these keys to send its mail.

**Do.** **[Server]** `sudo -u kora-deploy nano /opt/kora/.env`:

| Key | Value |
|---|---|
| `MAIL_HOST` | the SMTP server of 5.2, `smtp-relay.brevo.com` |
| `MAIL_SMTP_PORT` | `587` |
| `MAIL_USERNAME` | the SMTP login |
| `MAIL_PASSWORD` | the SMTP key |
| `MAIL_FROM` | `noreply@<DOMAIN>` — on the domain Brevo authenticated in 5.2, **never `<API_DOMAIN>`**: the authentication does not cover subdomains, and Brevo accepts the message, Kora logs `Mail sent`, and it never arrives |

**Check.** The command of step 4.3 still prints `valid`.

- [ ] Done

### 5.4 [Later] The site on `<DOMAIN>`

**Goal.** `<DOMAIN>` will present Kora's load-test results, release after release. It is a
static site, hosted **apart from the money server**: a visit peak or a flaw in the site never
touches Kora.

**Do**, once the site exists. **[GitHub]** a repository published with GitHub Pages, free, with
the custom domain `<DOMAIN>`. Then **[Contabo]**, zone `<DOMAIN>`:

| Type | Name | Value |
|---|---|---|
| `A` | `@` | `185.199.108.153` |
| `A` | `@` | `185.199.109.153` |
| `A` | `@` | `185.199.110.153` |
| `A` | `@` | `185.199.111.153` |
| `CNAME` | `www` | `<github-user>.github.io.` |

**Check.** `https://<DOMAIN>` shows the site, with GitHub's certificate.

- [ ] Done

---

## 6. Access for GitHub

### 6.1 [PC] A key for GitHub alone

**Goal.** GitHub needs to reach the server to deploy. It gets its own key — never yours — that can
be revoked alone.

**Do.**

**[PC]**

```powershell
ssh-keygen -t ed25519 -N '""' -C kora-ci -f $HOME\kora-ci
Get-Content $HOME\kora-ci.pub
```

The private half, `$HOME\kora-ci`, goes to the password manager now, and to GitHub in 6.3.

**Check.** `$HOME\kora-ci` and `$HOME\kora-ci.pub` exist.

- [ ] Done

### 6.2 [Server] Let that key run `kora-deploy`, and nothing else

**Goal.** `kora-deploy` belongs to the `docker` group, which is as powerful as root. So GitHub's
key gets no shell: whatever it sends, the server runs `kora-deploy`, which accepts only
`deploy api/vX.Y.Z sha256:<digest>`.

**Do.**

**[Server]**

```bash
sudo install -d -m 700 -o kora-deploy -g kora-deploy /home/kora-deploy/.ssh
sudo -u kora-deploy nano /home/kora-deploy/.ssh/authorized_keys
sudo chmod 600 /home/kora-deploy/.ssh/authorized_keys
```

In `nano`, one line: this prefix, then the `kora-ci.pub` line printed in 6.1:

```
command="/usr/local/bin/kora-deploy",restrict ssh-ed25519 AAAA... kora-ci
```

**Check.** **[PC]**

```powershell
ssh -i $HOME\kora-ci kora-deploy@<SERVER_IP>
```

It prints `refused: expected 'deploy api/v...'` and closes. No shell opens.

- [ ] Done

### 6.3 [Server + PC + GitHub] The `production` environment

**Goal.** The deployment reads its secrets from this environment, and waits for your approval.
Only release tags may deploy.

**Do.**

1. **[Server]** the line GitHub will trust the server by — read on the server itself, through your
   own SSH session, so it is the server's real key:
   `echo "<SERVER_IP> $(cut -d ' ' -f 1,2 /etc/ssh/ssh_host_ed25519_key.pub)"`. Copy the line it prints.
   (`ssh-keyscan` from Windows's own OpenSSH cannot negotiate with OpenSSH 9.6 and prints
   nothing.)
2. **[GitHub]** *Settings > Environments > New environment*, `production`:
   - *Required reviewers*: yourself;
   - *Deployment branches and tags*: *Selected*, add a **tag** rule `api/v*`;
   - *Environment secrets*:

   | Secret | Value |
   |---|---|
   | `VPS_HOST` | `<SERVER_IP>` |
   | `VPS_SSH_USER` | `kora-deploy` |
   | `VPS_SSH_PRIVATE_KEY` | the whole content of `$HOME\kora-ci` |
   | `VPS_SSH_KNOWN_HOSTS` | the line copied in step 1 |

3. **[PC]** `Remove-Item $HOME\kora-ci, $HOME\kora-ci.pub` — the key now lives in GitHub and in
   the password manager only.

**Check.** **[GitHub]** the environment shows four secrets, one reviewer, the rule `api/v*`.

- [ ] Done

---

## 7. GitHub settings

### 7.1 [GitHub] Protect `develop` and `main`

**Goal.** Nobody — you included — pushes directly to `develop` or `main`, rewrites or deletes
them, or merges a pull request whose checks are not green. Release tags can be neither moved nor
deleted.

**Do.** **[GitHub]** *Settings > Rules > Rulesets > New ruleset > Import a ruleset*: import, one
by one, `.github/rulesets/develop.json`, `main.json` and `release-tags.json` from the repository.

**Check.** Three rulesets, each *Active*.

- [ ] Done

### 7.2 [GitHub] Merges, Actions, security

**Goal.** Merge commits only, as Git Flow wants; read-only workflows by default; GitHub blocking a
secret pushed by mistake.

**Do.** **[GitHub]** *Settings*:

1. *General > Pull Requests*: only *Allow merge commits*; *Automatically delete head branches* on.
2. *Actions > General > Workflow permissions*: *Read repository contents*.
3. *Code security*: *Secret scanning* and *Push protection* on.
4. *Secrets and variables > Actions*: delete the repository secrets `SONAR_TOKEN` and
   `DISCORD_WEBHOOK_URL` — the environments `sonarqube-cloud` and `discord` hold them.
5. *Branches*: delete `release/api-v0.3`.

**Check.** Each setting shows as above.

- [ ] Done

---

## 8. First deployment

### 8.1 [PC] Tag the release

**Goal.** The tag `api/v0.3.0` on `main` starts the release: build, scan, publish, then deploy
after your approval. We do this step together.

**Do.**

**[PC]**, in the repository:

```powershell
git fetch origin
git tag -a api/v0.3.0 -m "api v0.3.0" origin/main
git push origin api/v0.3.0
```

**Check.** **[GitHub]** *Actions > API release* shows a run for `api/v0.3.0`.

- [ ] Done

### 8.2 [GitHub] Image built, then made public

**Goal.** The image is built, scanned, published and signed. The server downloads it without
credentials, so the package must be public — the code already is, and the image holds no secret.

**Do.**

1. **[GitHub]** wait for the job *Build, scan and publish the image* to turn green; the deployment
   now shows *Waiting for review*.
2. **[GitHub]** your profile, *Packages > kora-core > Package settings > Change visibility >
   Public*.

**Check.** The package shows *Public*.

- [ ] Done

### 8.3 [GitHub] Approve the deployment

**Goal.** Your approval is the last gate. The server then checks out the release, pulls the image
by its digest, starts the stack, waits for it to be healthy — and rolls back alone if it is not.

**Do.** **[GitHub]** the run, *Review deployments*, tick `production`, *Approve and deploy*.

**Check.** *Deploy to production* is green; Discord announces *api/v0.3.0 deployed to production*.

- [ ] Done

### 8.4 [PC] Check from outside

**Goal.** The internet sees what it should, and nothing more.

**Do and check.** **[PC]**

| Command | Expected |
|---|---|
| `curl.exe -i https://<API_DOMAIN>/payments/balance` | `401`, `application/problem+json`, a `Strict-Transport-Security` header |
| `curl.exe -i https://<API_DOMAIN>/actuator/health` | `404` |

- [ ] Done

### 8.5 [Server] Check on the server

**Goal.** The three services are healthy, and the release is recorded.

**Do and check.** **[Server]**

```bash
sudo -u kora-deploy sh -c 'cd /opt/kora && docker compose --env-file .env --env-file release.env -f docker-compose.yml -f docker-compose.prod.yml ps'
sudo -u kora-deploy cat /opt/kora/release.env
```

`postgres`, `app` and `caddy` are `healthy`; `release.env` names `api/v0.3.0` and a digest.

- [ ] Done

### 8.6 [PC] A real journey

**Goal.** The proof that matters: someone can sign up and use the wallet.

**Do.** From the mobile app pointed at `https://<API_DOMAIN>`: register, receive the code by mail,
log in, read the balance.

**Check.** The code arrives in the inbox, not in spam; the balance reads `0`.

- [ ] Done

---

## 9. Backups

### 9.1 [Backblaze] A bucket and its key

**Goal.** A private place outside Contabo for the backups, and a key that can write there and
nowhere else.

**Do.**

1. **[Backblaze]** `backblaze.com`, create an account (B2, free tier, no card).
2. **[Backblaze]** *Buckets > Create a Bucket*: a name of your own, *Private* → password manager,
   with the bucket's endpoint `s3.<region>.backblazeb2.com`.
3. **[Backblaze]** the bucket's *Lifecycle Settings*: keep prior versions for **30 days** — a
   deletion stays recoverable.
4. **[Backblaze]** *Application Keys > Add a New Application Key*: access to that bucket only,
   *Read and Write*. `keyID` and `applicationKey` → password manager; they are shown once.

**Check.** The bucket is private; the key is restricted to it.

- [ ] Done

### 9.2 [Server] `backup.env` and the first backup

**Goal.** Where the backups go, and the password that encrypts them. **That password is the only
way to read a backup**: it goes to the password manager before anything else.

**Do.**

**[Server]**

```bash
openssl rand -base64 48
```

→ password manager, as the backup password. Then:

**[Server]**

```bash
sudo -u kora-deploy cp /opt/kora/deploy/backup.env.example /opt/kora/backup.env
sudo chmod 600 /opt/kora/backup.env
sudo -u kora-deploy nano /opt/kora/backup.env
```

| Key | Value |
|---|---|
| `RESTIC_REPOSITORY` | `s3:https://s3.<region>.backblazeb2.com/<bucket>/kora` |
| `AWS_ACCESS_KEY_ID` | the `keyID` |
| `AWS_SECRET_ACCESS_KEY` | the `applicationKey` |
| `RESTIC_PASSWORD` | the backup password |
| `DISCORD_WEBHOOK_URL` | the Discord webhook, to hear of failures |

**[Server]**

```bash
sudo -u kora-deploy kora-backup init
```

**Check.** It answers *created restic repository*.

- [ ] Done

### 9.3 [Server] Nightly backups, weekly restore check

**Goal.** A backup every night; every Sunday, a restore into a throwaway database that proves the
ledger balances — without anyone thinking of it. And proof today that both work.

**Do.**

**[Server]**

```bash
sudo install -m 644 /opt/kora/deploy/systemd/kora-backup.service /opt/kora/deploy/systemd/kora-backup.timer /opt/kora/deploy/systemd/kora-backup-verify.service /opt/kora/deploy/systemd/kora-backup-verify.timer /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl enable --now kora-backup.timer kora-backup-verify.timer
sudo systemctl start kora-backup.service
sudo systemctl start kora-backup-verify.service
sudo journalctl -u kora-backup -u kora-backup-verify --since today
```

**Check.** The journal ends with *restore verified: … every transaction balanced*;
`systemctl list-timers 'kora-*'` shows both timers.

- [ ] Done

---

## 10. Point-in-time recovery

**Goal of the phase.** From losing up to a day of transactions to about a minute, and the database
back to any instant of the last seven days (ADR-015). It comes with the release `api/v0.4.0`,
which also moves PostgreSQL from Alpine to Debian, the same 17.7. **The order matters**: 10.1 to 10.3
before approving that release's deployment — without `walg.env` the new stack does not start,
and without its indexes rebuilt the database must not serve.

### 10.1 [Server] WAL-G

**Goal.** The archiver on the host, the exact binary its authors published; the PostgreSQL
container borrows it read-only.

**Do.**

**[Server]**

```bash
cd /tmp
curl -fsSLO https://github.com/wal-g/wal-g/releases/download/v3.0.9/wal-g-pg-24.04-amd64.tar.gz
echo "444ce216230c254edef803e098a59a1746806da3e0d55671d7b0f0082db14ef4  wal-g-pg-24.04-amd64.tar.gz" | sha256sum -c
tar -xzf wal-g-pg-24.04-amd64.tar.gz
sudo install -o root -g root -m 755 wal-g-pg-24.04-amd64 /usr/local/bin/wal-g
rm wal-g-pg-24.04-amd64 wal-g-pg-24.04-amd64.tar.gz
wal-g --version
```

**Check.** `sha256sum` answers `OK`; `wal-g --version` answers `v3.0.9`.

Not v3.0.10: it reserves each base backup's name with a conditional write (`If-None-Match`),
which Backblaze B2 refuses with `501 NotImplemented`, and it has no setting to skip it (ADR-015).

**Later, after replacing the binary or editing `walg.env`**, recreate the PostgreSQL container: it
reads `walg.env` when it is created, and a mounted file stays the one it was started with.

```bash
sudo -iu kora-deploy
cd /opt/kora
docker compose --env-file .env --env-file release.env -f docker-compose.yml -f docker-compose.prod.yml up -d --force-recreate --wait postgres
exit
```

- [ ] Done

### 10.2 [Server] `walg.env`

**Goal.** Where the archive goes, and the key that encrypts it. **That key is the only way to read
the archive**: it goes to the password manager before anything else.

**Do.** Once the tag `api/v0.4.0` exists (phase 8, steps 8.1 and 8.2):

**[Server]**

```bash
openssl rand -hex 32
```

→ password manager, as the WAL-G key. Then:

**[Server]**

`/opt/kora` belongs to `kora-deploy`: work in its shell.

```bash
sudo -iu kora-deploy
cd /opt/kora
git fetch --tags
(umask 077; git show api/v0.4.0:deploy/walg.env.example > walg.env)
nano walg.env
```

| Key | Value |
|---|---|
| `WALG_S3_PREFIX` | `s3://<bucket>/kora-wal` — the bucket's **name** only, as in `RESTIC_REPOSITORY` after `backblazeb2.com/`; never the endpoint |
| `AWS_ENDPOINT` | `https://s3.<region>.backblazeb2.com` |
| `AWS_REGION` | `<region>`, the part of the endpoint between `s3.` and `.backblazeb2.com` |
| `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY` | the same `keyID` and `applicationKey` as in `backup.env`: `grep -E '^AWS_(ACCESS_KEY_ID\|SECRET_ACCESS_KEY)=' backup.env` |
| `WALG_LIBSODIUM_KEY` | the WAL-G key |

**Check.** `ls -l walg.env` shows `-rw-------`, owner `kora-deploy`; `grep -c '<' walg.env` answers
`0` — no placeholder left. Then `exit`.

- [ ] Done

### 10.3 [Server] PostgreSQL on Debian, its text indexes rebuilt — before the deployment

**Goal.** Alpine sorts text by code point, Debian by locale, and every index on a text column was
built under the old order. Until it is rebuilt, a lookup can miss a row that exists — a phone
number not found at login, a duplicate let through at sign-up. So the application stops, the
database switches and is reindexed, and only then does anything serve again. A minute or two of
downtime.

**Do.**

**[Server]**

```bash
sudo -iu kora-deploy
cd /opt/kora
git fetch --tags && git checkout --quiet api/v0.4.0
C="docker compose --env-file .env --env-file release.env -f docker-compose.yml -f docker-compose.prod.yml"
$C stop caddy app
$C up -d --wait postgres
$C exec -T postgres sh -c 'reindexdb --username="$POSTGRES_USER" --all'
$C up -d --wait
$C ps
exit
```

The last `up` brings back the release that was running, on the new database; 10.4 then deploys
the new one the usual way.

**Check.** `reindexdb` lists every database without an error; `$C ps` shows the three services
`healthy`, `kora-postgres` on `postgres:17.7-trixie`.

- [ ] Done

### 10.4 [GitHub] Deploy `api/v0.4.0`

**Goal.** The release in production, through the usual path.

**Do.** Phase 8, steps 8.3 to 8.5, for `api/v0.4.0`.

**Check.** The deployment is green; `release.env` names `api/v0.4.0`.

- [ ] Done

### 10.5 [Server] Archiving works

**Goal.** Proof that segments reach Backblaze, before trusting them.

**Do.**

**[Server]**

```bash
sudo -iu kora-deploy
cd /opt/kora
C="docker compose --env-file .env --env-file release.env -f docker-compose.yml -f docker-compose.prod.yml"
$C exec -T postgres sh -c 'psql --username="$POSTGRES_USER" --dbname="$POSTGRES_DB" --command="SELECT pg_switch_wal()"'
sleep 10
$C exec -T postgres sh -c 'psql --username="$POSTGRES_USER" --dbname="$POSTGRES_DB" --command="SELECT archived_count, failed_count, last_failed_wal FROM pg_stat_archiver"'
exit
```

**Check.** `archived_count` above `0`, `failed_count` at `0`. Otherwise `$C logs postgres | grep -i
wal-g` names the cause — most often a value of `walg.env`.

- [ ] Done

### 10.6 [Server] Nightly base backup, and the restore checked today

**Goal.** A base backup every night, the anchor the archive is replayed over; and the weekly
check, now restoring both the dump and the archive, proven at once.

**Do.**

**[Server]**

```bash
sudo install -o root -g root -m 755 /opt/kora/deploy/kora-backup.sh /usr/local/bin/kora-backup
sudo install -m 644 /opt/kora/deploy/systemd/kora-backup-base.service /opt/kora/deploy/systemd/kora-backup-base.timer /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl enable --now kora-backup-base.timer
sudo systemctl start kora-backup-base.service
sudo systemctl start kora-backup-verify.service
sudo journalctl -u kora-backup-base -u kora-backup-verify --since today
```

**Check.** The journal shows *base backup stored*, then *restores verified, every transaction
balanced — dump: …; point in time: …, latest entry …*; `systemctl list-timers 'kora-*'` shows
three timers.

- [ ] Done

---

## 11. Monitoring

**Goal of the phase.** The machine and each of its services watched from outside the server, an
alert in Discord within minutes (ADR-016, [monitoring.md](./monitoring.md)). It comes with the
first release carrying `monitoring/`. **The order matters**: 11.1 to 11.4 before approving that
release, 11.5 right before it — without `alloy.env` the new stack does not start, and without the
environment `grafana-cloud` the release cannot load its rules. That release is `api/v0.5.0`: the
commands below name it.

**Two accounts, never mixed.** Every **[Server]** step says which one runs it:

| Account | Can | Cannot |
|---|---|---|
| `<ADMIN_USER>`, your own session | `sudo`, with its password | enter `/opt/kora` (`750`, owned by `kora-deploy`); run `docker` without `sudo` |
| `kora-deploy`, reached by `sudo -iu kora-deploy` | read and write `/opt/kora`; run `docker` | `sudo`: it has no password and is in no sudoers file |

From your session, a command on Kora's files is `sudo -u kora-deploy …` with an absolute path or
`git -C /opt/kora`, never after a `cd /opt/kora`. A block that opens `sudo -iu kora-deploy` ends
with `exit`; nothing in it calls `sudo`.

### 11.1 [Grafana Cloud + Discord + GitHub] The accounts

**Goal.** Where the metrics, the alerts and the dashboards live, and where an alert arrives.

**Do.**

1. **[Grafana Cloud]** `grafana.com`: an account, then a stack in a European region. The account
   opens on a 14-day trial of the paid plan and falls back to the free tier: nothing relies on the
   trial.
2. **[Grafana Cloud]** *Administration > Access policies*, one policy, `kora-alloy`, scope
   `metrics:write` only, one token: it goes on the server, step 11.3.
3. **[Grafana Cloud]** From the stack's page, *Prometheus > Details*, note the remote-write URL
   and the user id. In the stack's Grafana:
   - *Administration > Users and access > Service accounts*: `kora-dashboards`, role *Editor*, one
     token, with an expiry date noted in the password manager. *Editor* creates the folder `kora`,
     sets the rules' provisioning status and writes contact points and policies; it can neither
     touch data sources, teams nor plugins, nor read a contact point's secrets.
   - *Connections > Data sources*, the stack's Prometheus, `grafanacloud-<stack>-prom`: its uid,
     the last segment of the page's address.

   The stack has no hosted Alertmanager: the routing goes to Grafana's own, and nothing more is
   noted for it.
4. **[Discord]** A channel `#kora-alerts`, a webhook on it.
5. **[GitHub]** *Settings > Environments > New environment* `grafana-cloud`: no reviewer, tags
   `api/v*` only, its three secrets and its variable, as [deployment.md](./deployment.md) §6
   lists them. The release loads the routing, the rules and the dashboards from there.

Everything → password manager, entry **Kora — monitoring**.

**Check.** **[PC]**
`Invoke-RestMethod -Method Post -ContentType 'application/json' -Body '{"content":"test"}' <WEBHOOK_URL>`
posts in `#kora-alerts`.

- [ ] Done

### 11.2 [Server] The monitoring role's password

**Goal.** `kora_monitor` gets a password of its own before the release that creates it, and
`.env` holds every key of the release's `.env.example`.

**Do.** **[Server]**, your session. `/opt/kora` is still on the previous release: its files do
not know the new keys yet, so they are read from the tag.

```bash
TAG=api/v0.5.0
sudo -u kora-deploy git -C /opt/kora fetch --tags
sudo -u kora-deploy git -C /opt/kora show "$TAG:.env.example" | grep -B2 -A1 '^POSTGRES_MONITOR_USER='
openssl rand -hex 16
sudo -u kora-deploy nano /opt/kora/.env
```

The `grep` prints the block to add, with its comment; `openssl` the password → password manager.
In `nano`, after `POSTGRES_APP_PASSWORD`, add that block, the password in place of
`<openssl rand -hex 16>`.

**Check.** Every key of the release's `.env.example` is in `.env` — this prints nothing:

```bash
sudo -u kora-deploy bash -c 'comm -23 <(git -C /opt/kora show "$1:.env.example" | grep -oE "^[A-Z_][A-Z0-9_]*=" | sort -u) <(grep -oE "^[A-Z_][A-Z0-9_]*=" /opt/kora/.env | sort -u)' _ "$TAG"
```

- [ ] Done

### 11.3 [Server] `alloy.env`

**Goal.** The agent's only secret, beside the others.

**Do.** **[Server]**, your session. The file starts as the release's `deploy/alloy.env.example`,
read from the tag, created readable by `kora-deploy` alone:

```bash
TAG=api/v0.5.0
sudo -u kora-deploy sh -c 'umask 077; git -C /opt/kora show "$1:deploy/alloy.env.example" > /opt/kora/alloy.env' _ "$TAG"
sudo -u kora-deploy nano /opt/kora/alloy.env
```

In `nano`, each `<…>` replaced by its value from 11.1: the remote-write URL (it ends in
`/api/prom/push`), the Prometheus user id, the `kora-alloy` token.

**Check.**

```bash
sudo ls -l /opt/kora/alloy.env
sudo -u kora-deploy grep -c '<' /opt/kora/alloy.env
```

`-rw-------`, owned by `kora-deploy`; the `grep` answers `0`, no placeholder left.

- [ ] Done

### 11.4 [Server] The textfiles: backups and containers

**Goal.** The backups say when they last succeeded; the containers' state is written every 15 s.

**Do.** **[Server]**, your session — every line but the `git` ones needs `sudo`, so not in a
`kora-deploy` shell. The scripts and units come from the tag; `/usr/local/bin` keeps root's copy,
which a release cannot rewrite. `kora-deploy.sh` changes in this release too (its rollback
message), so it is reinstalled with the others:

```bash
TAG=api/v0.5.0
sudo -u kora-deploy git -C /opt/kora fetch --tags
sudo install -d -o kora-deploy -g kora-deploy -m 755 /var/lib/kora-metrics
for script in kora-deploy kora-backup kora-container-metrics; do
  sudo -u kora-deploy git -C /opt/kora show "$TAG:deploy/$script.sh" > "/tmp/$script"
  sudo install -o root -g root -m 755 "/tmp/$script" "/usr/local/bin/$script" && rm "/tmp/$script"
done
for unit in kora-container-metrics.service kora-container-metrics.timer; do
  sudo -u kora-deploy git -C /opt/kora show "$TAG:deploy/systemd/$unit" | sudo tee "/etc/systemd/system/$unit" > /dev/null
done
sudo systemctl daemon-reload
sudo systemctl enable --now kora-container-metrics.timer
sudo systemctl start kora-backup.service
```

`kora-backup.service` makes a real dump, a minute or two: it is the success the textfile records.

**Check.**

```bash
ls -l /var/lib/kora-metrics
systemctl list-timers kora-container-metrics.timer
kora-deploy
```

`kora-containers.prom`, refreshed every 15 s, and `kora-backup-dump.prom`, both `-rw-r--r--`,
owned by `kora-deploy`; the timer listed with its next run; `kora-deploy` answers
`refused: expected 'deploy api/v...'` — the script answers whoever calls it, and does nothing.

- [ ] Done

### 11.5 [Server + GitHub] The network, then the release

**Goal.** `kora-net` takes its fixed subnet. `kora-deploy` only runs `up`, which cannot change an
existing network's addressing: the stack is stopped first, by hand.

**Do.** Outside usage hours, with the deployment of the release waiting for approval. If a first
attempt already failed — 11.2 to 11.4 not done — `kora-deploy` rolled back to the previous
release, which runs again: same procedure, then *Actions > API release > Run workflow* on the tag
instead of the approval of the failed run.

**[Server]**, as `kora-deploy`:

```bash
sudo -iu kora-deploy
cd /opt/kora
docker compose --env-file .env --env-file release.env -f docker-compose.yml -f docker-compose.prod.yml down
exit
```

Volumes stay. Then **[GitHub]** approve the deployment at once: the release creates the network
and starts the stack, the agent with it.

**Check.** *Deploy to production* green. **[Server]**, your session:

```bash
sudo docker network inspect kora-net --format '{{range .IPAM.Config}}{{.Subnet}}{{end}} {{range .Containers}}{{.Name}}={{.IPv4Address}} {{end}}'
```

`10.250.0.0/24` and the three addresses; the downtime, from `down` to green, noted in the log.

- [ ] Done

### 11.6 [Server] `kora_monitor` on the existing volume

**Goal.** The role exists: the role script runs only on a fresh volume, so it is run again by
hand. It is idempotent.

**Do.** **[Server]**, as `kora-deploy`:

```bash
sudo -iu kora-deploy
cd /opt/kora
C="docker compose --env-file .env --env-file release.env -f docker-compose.yml -f docker-compose.prod.yml"
$C exec -T postgres sh /docker-entrypoint-initdb.d/10-kora-roles.sh
$C exec -T postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "SELECT pg_has_role('"'"'kora_monitor'"'"', '"'"'pg_monitor'"'"', '"'"'MEMBER'"'"')"'
exit
```

**Check.** The last query answers `t`. Within a minute, the agent's `pg_up` turns to 1 (11.7).

- [ ] Done

### 11.7 [Grafana Cloud] The agent's data arrives

**Goal.** Every job reports, within the series budget.

**Do.** **[Grafana Cloud]** *Explore*, data source Prometheus:

```
up{host="kora-prod"}
pg_up{host="kora-prod"}
count({host="kora-prod"})
```

**Check.** `up` is 1 for `node`, `app-readiness`, `postgres`, `caddy`, `alloy`; `pg_up` is 1; the
count is **under 4 000**. Above it, `topk(10, count by (__name__) ({host="kora-prod"}))` names what
to trim. From your PC, `Test-NetConnection <SERVER_IP> -Port 9180` fails, and
`curl.exe -s https://<API_DOMAIN>/health` answers `{"status":"UP"}`.

- [ ] Done

### 11.8 [GitHub] The rules, the routing and the dashboards

**Goal.** The 24 rules evaluated, their alerts sent to `#kora-alerts`, both dashboards in place.

**Do.** Nothing by hand: the release of 11.5 loaded them, in its job *Load the monitoring into
Grafana Cloud* ([monitoring.md §4.2](./monitoring.md#42-loading-the-rules-the-routing-and-the-dashboards)).
If that job is red, fix its cause — most often a secret of step 11.1.5 — and run the workflow
again on the tag.

**Check.** The job is green; *Alerting > Alert rules* lists the folder `kora`, every rule
*Normal*; *Alerting > Contact points* holds `kora-discord`, and *Notification policies* sends to it — except, for an hour, `KoraBackupNeverRecorded` if a backup step has not run since 11.4;
*Dashboards* holds *Kora — Machine* and *Kora — Services*.

- [ ] Done

### 11.9 [Grafana Cloud] The external probe

**Goal.** The API seen as a client sees it.

**Do.** **[Grafana Cloud]** *Testing & synthetics > Synthetics > Add check*, HTTP: job name
**`kora-health`**, target `https://<API_DOMAIN>/health`, every 2 minutes, two probes in Europe,
valid status 200. About 43 000 executions a month: check it against the free tier's quota shown
there.

**Check.** `probe_success{job="kora-health"}` is 1 from both probes; *Kora — Services*' status row
is green, opened from your phone.

- [ ] Done

### 11.10 [Server] Every alert, once

**Goal.** Each alert has reached Discord once, end to end.

**Do.** The table of [monitoring.md §6](./monitoring.md#6-proving-every-alert).

**Check.** Every row ticked, its delay noted.

- [ ] Done

---

## Log

| Date | Step | Note |
|---|---|---|
| | | |
