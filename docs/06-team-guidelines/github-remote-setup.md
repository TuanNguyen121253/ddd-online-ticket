# GitHub Remote Setup & Initial Push Guide (`ddd-online-ticket`)

**Scope:** Preparing a local Git repository (`master` ➔ `main`), configuring SSH authentication on Ubuntu, creating an empty GitHub repository, and pushing commits and annotated release tags (`v1.0.0` – `v1.3.0`).

---

## 1. Pre-Push Safety Check

Before pushing to a public or private GitHub repository, verify that local runtime logs, load-test binary outputs, and Docker volume data are ignored by `.gitignore` and that no sensitive credentials are tracked:

```bash
git status
```

* Confirm **`app.log`**, **`app.log.*.gz`**, **`performance-tests/vegeta/reports/`**, **`performance-tests/jmeter/reports/`**, and **`environment/data/`** do **not** appear under untracked files.
* Review your local commit history and annotated milestone tags:
  ```bash
  git log --oneline -n 10
  git tag -l -n1
  ```

---

## 2. Configure SSH Authentication on Ubuntu (Avoid HTTPS Password Prompts)

Using SSH (`git@github.com:...`) authenticates automatically without prompting for a username or personal access token on every push.

### Step 1: Check or Generate an SSH Key
```bash
# Check if an SSH key already exists
ls -al ~/.ssh

# If no key exists, generate an Ed25519 key (press Enter 3 times for default path & empty passphrase)
ssh-keygen -t ed25519 -C "your_email@example.com"
eval "\$(ssh-agent -s)"
ssh-add ~/.ssh/id_ed25519
```

### Step 2: Add the Public Key to Your GitHub Account
1. Print your public key and copy the entire output line (`ssh-ed25519 AAAA...`):
   ```bash
   cat ~/.ssh/id_ed25519.pub
   ```
2. Open [GitHub SSH and GPG Keys Settings](https://github.com "GitHub SSH and GPG keys settings") ➔ **New SSH key** ➔ paste the key ➔ click **Add SSH key**.
3. Verify SSH authentication from your terminal:
   ```bash
   ssh -T git@github.com
   # Expected output: Hi <YOUR_USERNAME>! You've successfully authenticated, but GitHub does not provide shell access.
   ```

---

## 3. Create the Empty Repository on GitHub

1. Open [Create a New Repository on GitHub](https://github.com "github create new repository") while signed into your GitHub account.
2. Set **Repository name** to `ddd-online-ticket`.
3. Select **Public** (recommended for portfolio showcasing) or **Private**.
4. **Leave all initialization checkboxes unchecked** (*Add a README file*, *Add .gitignore*, *Choose a license*) so the remote repository starts completely empty and avoids `unrelated histories` conflicts.
5. Click **Create repository**.

---

## 4. Rename `master` ➔ `main`, Link `origin`, and Push

Run these commands from the `ddd-online-ticket/` root directory (replace `<YOUR_USERNAME>` with your GitHub username):

```bash
# 1. Rename local 'master' branch to 'main' to match GitHub's default branch
git branch -M main

# 2. Add (or switch) the 'origin' remote to use SSH
git remote add origin git@github.com:<YOUR_USERNAME>/ddd-online-ticket.git
# If 'origin' was already added with HTTPS, switch it to SSH with:
# git remote set-url origin git@github.com:<YOUR_USERNAME>/ddd-online-ticket.git

# 3. Verify the remote URL
git remote -v

# 4. Push 'main' and set upstream tracking (-u) so future pushes only need 'git push'
git push -u origin main

# 5. Push all annotated milestone tags (v1.0.0, v1.1.0, v1.2.0, v1.3.0)
git push origin --tags
```

---

## 5. Ongoing Daily Workflow & Troubleshooting

* **Push new commits:**
  ```bash
  git push
  ```
* **Push a single new milestone tag (e.g., `v1.4.0`):**
  ```bash
  git push origin v1.4.0
  ```
* **Troubleshooting `ERROR: Repository not found`:**
  * Run `ssh -T git@github.com` to verify which GitHub username owns the active SSH key, and confirm that the empty repository has already been created on GitHub under that exact account name.
* **Troubleshooting `rejected — fetch first` (if a README was accidentally created on GitHub):**
  ```bash
  git pull origin main --allow-unrelated-histories
  git push -u origin main
  ```
