# Omni-Bar

**A floating command bar for Android that works hand in hand with your Windows laptop.**

Double-press a volume key anywhere and a small bar appears over whatever you're doing. From it you can do quick maths, grab any text on the screen, send things to your laptop, bring things back from it, unlock it with your fingerprint, and more. Flick your wrist and the video, web page or photo you're looking at jumps to your laptop; flick toward yourself and what's on the laptop lands on your phone.

Everything stays on **your own Wi-Fi** between **your own phone and your own laptop**. No account, no cloud, no ads, no tracking.

<p align="center">
  <img src="images/bar.gif" width="230" alt="Opening the bar and calculating">&nbsp;&nbsp;
  <img src="images/toss.gif" width="230" alt="Toss: the page flies off to the laptop">&nbsp;&nbsp;
  <img src="images/catch.gif" width="230" alt="Catch: the laptop's page lands on the phone">
</p>
<p align="center"><sub>Open the bar and calculate &nbsp;·&nbsp; Toss a page to the laptop &nbsp;·&nbsp; Catch the laptop's page</sub></p>

---

## Contents

1. [What Omni-Bar can do](#what-omni-bar-can-do)
2. [What you need](#what-you-need)
3. [Step 1: Set up the phone](#step-1-set-up-the-phone)
4. [Step 2: Set up the laptop](#step-2-set-up-the-laptop)
5. [Step 3: Connect the phone and the laptop](#step-3-connect-the-phone-and-the-laptop)
6. [How to use every feature](#how-to-use-every-feature)
7. [PC Unlock (advanced, optional)](#pc-unlock-advanced-optional)
8. [Troubleshooting](#troubleshooting)
9. [Privacy and security](#privacy-and-security)
10. [Uninstalling](#uninstalling)
11. [For developers: building from source](#for-developers-building-from-source)
12. [Licence](#licence)

---

## What Omni-Bar can do

| Feature | In one line |
|---|---|
| **The bar** | Double-press a volume key in any app: a search-style bar opens on top. |
| **Calculator** | Type `1850 + 18%` or `999 gst 18` and see the answer as you type. |
| **Smart chips** | The bar spots OTPs, UPI IDs, phone numbers, links and tracking codes on your screen and offers one-tap Copy / WhatsApp / Open. |
| **Grab text** | Highlights all the text on the screen (even in apps that don't let you select it) so you can tap pieces and copy them. |
| **Quick commands** | `wa 98765 43210`, `timer 5`, `wifi`, `bt`, `hotspot`, `battery`, `? anything` to search… |
| **Beam / From PC** | Send text or a picture to the laptop's clipboard, or pull the laptop's clipboard to the phone. |
| **Fling: toss** | Flick the phone toward the laptop: the YouTube video (at the same second), web page, Maps place, photo (original quality) or screen opens on the laptop. |
| **Fling: catch** | Flick the phone toward yourself: the laptop's video (at the same second), web page, photo or window comes to the phone. |
| **Snap to Laptop** | Take a photo or share any picture: it lands on the laptop's clipboard, ready to paste. |
| **Handoff** | Continue the page you're reading in the laptop's browser, from the bar or the share menu. |
| **Typed links** | Type `youtube.com` in the bar: open it on the phone or on the laptop. |
| **Ghost Keyboard** | Type on the laptop's keyboard and the text appears in the phone's text box (WhatsApp, notes, anything). |
| **Lock / Unlock the laptop** | One button in the bar, or one tap on the **Laptop widget** on your home screen, locks the laptop; unlock it with your fingerprint (with PC Unlock). |
| **Find my laptop** | The phone finds the laptop by itself on any Wi-Fi or hotspot, even when its address changes. |
| **Payments safe** | Omni-Bar switches itself off when you open Google Pay, PhonePe, Paytm and other UPI apps, so payments are never blocked. |
| **Looks** | Three bar styles (Glass, Flex, Obsidian), colours from your wallpaper, light and dark mode. |

---

## What you need

**Phone**
- Android 10 or newer (Android 13+ recommended).
- About 10 MB of space.

**Laptop**
- Windows 10 or Windows 11.
- Python 3 (free, the steps below show how to install it).

**Both**
- The phone and the laptop on the **same Wi-Fi**, or the laptop connected to the **phone's hotspot**.

---

## Step 1: Set up the phone

### 1.1 Download the app

1. On your phone, open this page: **https://github.com/Meet46/Omni-Bar/releases/latest**
2. Under **Assets**, tap **`Omni-Bar-v1.1.apk`** to download it.

### 1.2 Install it

1. Open the downloaded file (from the notification, or **Files › Downloads**).
2. Android asks whether to allow installing apps from your browser or file manager. Tap **Settings**, switch **Allow from this source** on, then go back.
3. Tap **Install**.
4. If Google Play Protect shows a warning ("unknown app"), tap **More details › Install anyway**. This appears for any app that isn't from the Play Store.

### 1.3 Give Omni-Bar its permissions

Open **Omni-Bar**. At the top of its home screen is a **Setup** checklist. Tap each row that isn't green yet:

| Row | What to do | Why it's needed |
|---|---|---|
| **Display over other apps** | Find Omni-Bar in the list and switch it **on**. | So the bar can appear on top of other apps. |
| **Omni-Bar Accessibility Service** | Tap **Installed apps** (or **Downloaded apps**) › **Omni-Bar** › switch it **on** › **Allow**. | So the volume-key shortcut works and the bar can read the screen's text when you ask it to. |
| **Unrestricted battery** | Choose **Unrestricted** (or "Don't optimise"). | So Android doesn't put Omni-Bar to sleep. |
| **Local network access** (Android 17+) | Tap **Allow**. | So the phone may talk to your laptop on your Wi-Fi. |

> **"Restricted setting" message?** On Android 13 and newer, apps installed from a file can't turn on Accessibility straight away. Go to **Settings › Apps › Omni-Bar**, tap the **⋮** menu (top right) › **Allow restricted settings**, confirm with your PIN or fingerprint, then try the Accessibility row again.

When all rows are green, the checklist turns into a single green line: **All set. Omni-Bar is ready.**

<p align="center"><img src="images/dashboard.png" width="300" alt="Omni-Bar's home screen with the Setup checklist all set"></p>

### 1.4 Try it

Go to any app and **press Volume Down twice quickly**. The bar opens. Press twice again (or tap outside it) to close it.

A single press still changes the volume as normal; only a quick double press opens the bar.

---

## Step 2: Set up the laptop

The laptop runs a small, free helper program (the **receiver**) that the phone talks to. You set it up **once**; after that it starts by itself whenever you turn the laptop on.

### 2.1 Install Python

1. Go to **https://www.python.org/downloads/** and click the big yellow **Download Python** button.
2. Open the downloaded installer.
3. **Important:** at the bottom of the first screen, tick **"Add python.exe to PATH"**.
4. Click **Install Now** and wait until it says *Setup was successful*.

### 2.2 Get the receiver

Pick either way:

- **From GitHub:** on the laptop, open **https://github.com/Meet46/Omni-Bar**, click **`omni_windows_receiver.py`**, then the **Download raw file** button (the arrow pointing down, top right of the file).
- **From the phone:** in Omni-Bar, scroll to **Windows 11 Bridge** and tap **Share Script** (for example to email or WhatsApp it to yourself), then save it on the laptop as `omni_windows_receiver.py`.

Make a folder you'll keep, for example **Documents › Omni-Bar**, and put `omni_windows_receiver.py` in it.

### 2.3 Run the one setup command

1. Open the folder where you put the file.
2. Right-click an empty spot in the folder › **Open in Terminal**.
   (On Windows 10: click the address bar at the top, type `powershell`, press Enter.)
3. On the phone, in Omni-Bar › **Windows 11 Bridge**, you'll see a line like this, with **your own PIN** in it. Type it in the Terminal (or tap it on the phone to copy it and send it to yourself):

   ```
   python omni_windows_receiver.py --install 1234 8765
   ```
   `1234` is your PIN (the app makes one for you) and `8765` is the port. Use the numbers your app shows.
4. Press Enter. It prints **"Done. The Omni-Bar receiver now runs by itself"**.
5. If **Windows Security** asks whether to allow Python on networks, tick **Private networks** and click **Allow**.

That's it. From now on:
- the receiver starts hidden every time you sign in to Windows,
- it restarts by itself if it ever stops,
- a small **Omni-Bar icon** next to the clock shows it's running (**indigo** = on, **grey** = off). Click it to see your PIN and the laptop's address, or to **Stop**, **Start** or **Restart** it.

### 2.4 Make sure your Wi-Fi is "Private"

Windows blocks other devices on **Public** networks. On the laptop: **Settings › Network & internet › Wi-Fi › (your network) › Network profile type › Private**. Do the same for your phone's hotspot if you use it.

---

## Step 3: Connect the phone and the laptop

1. Put the phone and laptop on the **same Wi-Fi** (or connect the laptop to the phone's hotspot).
2. On the phone, open Omni-Bar and scroll to **Windows 11 Bridge**.
3. Tap **Find my laptop**. After a moment it says **Found <your laptop> at <address>** and fills in the address for you.
4. Tap **Test Beam to Windows 11**. You should see a green **Connected · <your laptop>**, and *Hello from Omni-Bar ✓* lands on the laptop's clipboard.

You never need to type the laptop's address again: if it changes (another Wi-Fi, a hotspot), the phone finds the laptop by itself.

<p align="center"><img src="images/dashboard-connection.png" width="300" alt="The Windows 11 Bridge card showing Connected"></p>

---

## How to use every feature

### Opening the bar

- **Double-press Volume Down** in any app. You can switch to **Volume Up** in Omni-Bar › **Trigger**.
- Or turn on **Floating edge pill** (Omni-Bar › Trigger): a thin handle on the screen's edge; tap it to open the bar, drag it to move it.

The bar has a text box at the top, a preview line, a row of **chips** (one-tap actions), and a toolbar at the bottom: **Beam**, **From PC**, **Lock**, **Re-scan**, **Close**.

<p align="center"><img src="images/bar-flex.png" width="300" alt="The bar open over a web page, with its chips and toolbar"></p>

### Calculator

Just type a sum. The answer shows as you type; press Enter or tap it to copy it.

<p align="center"><img src="images/calculator.png" width="300" alt="1850 + 18% = 2,183.00 in the bar"></p>

| You type | You get |
|---|---|
| `1850 + 18%` | 2,183 (adds 18 %) |
| `500 - 10%` | 450 |
| `999 gst 18` | 1,178.82 (price plus 18 % GST) |
| `1180 - gst 18` | 1,000 (takes GST out of a price that includes it) |
| `(12 + 8) * 3 / 4` | 15 |

### Smart chips

When the bar opens, it reads the screen and turns useful things into chips:

| On screen | Chip |
|---|---|
| A one-time password (OTP) | **Copy OTP · 482913** |
| A UPI ID | **Copy** it |
| A phone number | **WhatsApp** it, or copy it |
| A link | **Open** it, or **Open on Laptop** |
| A tracking or order code | **Copy** it |
| A web page in Chrome, Brave, Edge or Samsung Internet | **Continue on laptop** |
| A text box you tapped before opening the bar | **Ghost Keyboard** |

Tap **Recent** at the end of the row to see what you copied or calculated before.

### Grab text (copy text from anywhere)

1. Open the bar on any screen (Instagram, a website, a chat…).
2. Tap **Grab text**.
3. The bar steps aside and all the text on the screen lights up. **Tap** the pieces you want (a blue check appears). **Long-press** one to pick only part of it.
4. Tap **Copy** (or **Beam** to send it to the laptop).

<p align="center"><img src="images/grab-text.gif" width="260" alt="Grab text: the page's text lights up and two paragraphs are picked"></p>

### Quick commands

Type these in the bar:

| Command | What it does |
|---|---|
| `wa 98765 43210` | Opens a WhatsApp chat with that number (without saving the contact). |
| `timer 5` | Starts a 5-minute timer. |
| `wifi` or `net` | Opens the Internet settings panel. |
| `bt` | Opens Bluetooth settings. |
| `hotspot` | Opens hotspot settings. |
| `battery` | Opens battery settings. |
| `? paneer recipe` or `g paneer recipe` | Searches Google. |
| `youtube.com` (any link) | Offers **Open on Phone** and **Open on Laptop**. |
| `beam hello` | Puts "hello" on the laptop's clipboard. |
| `pc` | Sends the phone's clipboard (text or picture) to the laptop. |
| `from pc` or `pull` | Brings the laptop's clipboard (text or picture) to the phone. |
| `pc open youtube` | Opens YouTube (or any site) on the laptop. |
| `pc search paneer recipe` | Searches Google on the laptop. |
| `pc lock` | Locks the laptop. |
| `pc unlock` | Unlocks the laptop with your fingerprint (needs [PC Unlock](#pc-unlock-advanced-optional)). |
| `snap` | Takes a photo and sends it to the laptop. |
| `ghost` | Starts Ghost Keyboard (tap a text box first). |

### Beam and From PC (shared clipboard)

- **Beam** (toolbar): sends what you typed in the bar, or the phone's clipboard, to the **laptop's clipboard**. Press **Ctrl+V** on the laptop to paste it. A copied **picture** goes too.
- **From PC** (toolbar): brings the **laptop's clipboard** to the phone. If the laptop has a picture copied (for example a screenshot made with **Win+Shift+S**), it's saved in your phone's gallery (**Pictures › Omni-Bar**) and copied.

### Fling: toss and catch with a flick of the wrist

The **flick** is a quick snap of the wrist, like tossing a playing card, then holding still. Its **direction** decides what happens:

| Flick | Name | What happens |
|---|---|---|
| **Toward the laptop** | **Toss** | What's on your phone goes to the laptop. |
| **Toward yourself** | **Catch** | What's on the laptop comes to your phone. |

**What a toss sends:**

| On the phone | On the laptop |
|---|---|
| A YouTube video | The same video plays **from the same second** (the phone pauses). |
| A web page | The page opens in the browser. |
| A place in Google Maps | That place opens in Google Maps. |
| A photo in Google Photos | **The original photo file**, full quality, with its own name. |
| Selected text in an app | It goes on the laptop's clipboard. |
| Anything else | A picture of the screen. |

**What a catch brings** (from the window that's in front on the laptop):

| On the laptop | On the phone |
|---|---|
| A YouTube video in the browser | Opens in the YouTube app **at the same second** (the laptop pauses). |
| A web page | Opens in the phone's browser. |
| A photo open in the Photos app | **The original file**, saved in your gallery and opened. |
| Any other window | A full-quality picture of that window. |

You'll see it happen: on a toss the screen lifts off as a card and flies off the top of the phone; on a catch the laptop's window falls into the phone as a card.

<p align="center">
  <img src="images/toss.gif" width="240" alt="Toss">&nbsp;&nbsp;
  <img src="images/catch.gif" width="240" alt="Catch">
</p>
<p align="center"><sub>Toss (left) &nbsp;·&nbsp; Catch (right)</sub></p>

**Tips**
- A small, sharp snap of the wrist works best; a slow movement, shaking or just picking the phone up doesn't count.
- Practise inside the Omni-Bar app: flicks there do nothing, so you can't send anything by accident.
- **Original photos:** in Omni-Bar › **Fling**, tap **Original photos** and choose **Allow all**. With "Select photos" only, most photos go as a picture of the screen instead.
- Fling only listens while the screen is on and unlocked. Switch it off any time in Omni-Bar › **Fling** (then the motion sensor isn't used at all).

<p align="center"><img src="images/dashboard-fling.png" width="300" alt="Dashboard: the Fling and Snap to Laptop settings"></p>

### Snap to Laptop (pictures)

- Type `snap` in the bar (or tap **Snap a photo now** in Omni-Bar) to take a photo: it lands on the **laptop's clipboard**. Press **Ctrl+V** in WhatsApp Web, Word, Gmail, Paint… to paste it. It's also saved on the laptop in **Pictures › Omni-Bar**.
- Or, in any app's **Share** menu, choose **Snap to laptop**.

### Handoff (continue on the laptop)

- Reading a page in Chrome, Brave, Edge or Samsung Internet? Open the bar and tap **Continue on laptop**: it opens there.
- From any app's **Share** menu, choose **Open on laptop**: a link opens in the laptop's browser, plain text goes to its clipboard.

### Ghost Keyboard (type on the laptop, text appears on the phone)

1. On the phone, tap the text box you want to type in (a WhatsApp chat, a note…).
2. Open the bar and tap **Ghost Keyboard** (or type `ghost`).
3. A small window opens on the laptop. Type there: the text appears live on the phone.
   - **Enter** sends the message (it presses the app's Send button for you).
   - **Shift+Enter** makes a new line.
   - **Esc** finishes.
4. To stop from the phone, tap **Stop** on the small "Typing from laptop" pill.

It never types into password boxes and never presses Send in payment apps.

### Lock and unlock the laptop

The bar's toolbar has a **Lock** button. It shows **Unlock** while the laptop is locked and **Asleep** while it's asleep.
- **Lock** locks the laptop at once (same as Win+L).
- **Unlock** unlocks it after your fingerprint (needs [PC Unlock](#pc-unlock-advanced-optional)).

**Laptop widget (home screen).** No need to open the bar: Omni-Bar › **PC Unlock** › **Add Laptop widget** puts a widget on your home screen (or long-press the home screen › Widgets › Omni-Bar). It shows whether the laptop is **Locked**, **Unlocked** or **Asleep**; tap it to lock, or tap and touch the fingerprint sensor to unlock. Pick its look under **Widget style**: **Glass** (tinted glass), **Mono** (black and white) or **Flex** (your wallpaper's colours). Make it short and it becomes a pill.

### Find my laptop

The laptop's address changes when it joins another Wi-Fi or a hotspot. Omni-Bar finds it again by itself whenever a request can't reach it. You can also tap **Find my laptop** in Omni-Bar › Windows 11 Bridge at any time.

It works on home Wi-Fi, on your phone's hotspot, and on iPhone hotspots.

### Payment apps (Google Pay, PhonePe, Paytm…)

UPI payment apps refuse to pay while an app like Omni-Bar has its Accessibility service on, or is even running in the background. So Omni-Bar **switches itself off** the moment you open Google Pay, PhonePe, Paytm, BHIM, CRED, MobiKwik or Freecharge, tells you so, and while it's off nothing of it keeps running (not even for the Laptop widget).

**Turn it back on after paying** with the volume keys (set this up once):
1. In Omni-Bar › **Payments**, tap **Turn back on with the volume keys**.
2. In the Accessibility settings, open **Omni-Bar** and switch on **Omni-Bar shortcut**. Back in Omni-Bar, the row now says **Ready**.
3. After paying, **hold both volume keys for 3 seconds**: Omni-Bar is back on.

If holding the volume keys starts TalkBack (or something else) instead, the row says **Set up**: do step 2 again.

You can switch this behaviour off in Omni-Bar › **Payments** (then turn Omni-Bar off yourself before paying).

<p align="center"><img src="images/dashboard-more.png" width="300" alt="Dashboard: Ghost Keyboard, Payments and PC Unlock settings"></p>

### Looks

In Omni-Bar › **Trigger › Bar style**:
- **Glass**: frosted glass over the app below (default).
- **Flex**: a Pixel-style look with colours from your wallpaper; follows light and dark mode.
- **Obsidian**: solid black.

When the phone connects to your laptop (Test Beam, Find my laptop), when a Catch lands, and when the laptop answers again after sleeping, a wave of light ripples down the screen, like iPhone's NameDrop (Android 13 and newer).

<p align="center">
  <img src="images/bar-glass.png" width="230" alt="Glass style">&nbsp;&nbsp;
  <img src="images/bar-flex.png" width="230" alt="Flex style">&nbsp;&nbsp;
  <img src="images/bar-obsidian.png" width="230" alt="Obsidian style">
</p>
<p align="center"><sub>Glass &nbsp;·&nbsp; Flex &nbsp;·&nbsp; Obsidian</sub></p>

### The laptop's tray icon

Click the Omni-Bar icon next to the laptop's clock:

| Icon | Menu |
|---|---|
| **Indigo** (on) | Your PIN and the laptop's address, **Stop**, **Restart** |
| **Grey** (off) | **Start** |

If you don't see the icon, click the **^** arrow next to the clock.

---

## PC Unlock (advanced, optional)

PC Unlock lets you unlock the laptop's **Windows sign-in screen** with your **phone's fingerprint**: type `pc unlock` in the bar, or tap **Unlock** in the toolbar.

> **Please read before installing.** PC Unlock adds a small plugin to the Windows sign-in screen. It is careful (it never hides or changes your normal PIN or password sign-in, and it has an off switch), but anything that touches sign-in deserves care. Follow every step, especially the restore point, and keep the [recovery steps](#if-something-goes-wrong) handy (a photo of them on your phone is perfect).

### What you need

- Your Windows account's **password** (not only the PIN). If you sign in with a Microsoft account, it's your Microsoft account password.
- **System Protection** turned on: Start › search **Create a restore point** › select drive **C:** › **Configure** › **Turn on system protection** › OK.
- If your laptop uses **BitLocker** (most do), your **recovery key** saved somewhere off the laptop: **https://account.microsoft.com/devices/recoverykey**
- Steps 1–3 of this guide done (the receiver running and the phone connected).

### Install it

1. Download **`OmniBar-PC-Unlock-x64.zip`** from **https://github.com/Meet46/Omni-Bar/releases/latest** and extract it to a folder you'll keep, for example `C:\OmniBar-Unlock`.
2. Open an **administrator** terminal: Start › type **Terminal** › right-click it › **Run as administrator** › Yes. Then go to the folder:
   ```
   cd C:\OmniBar-Unlock
   ```
3. Create a restore point (a safety net):
   ```
   powershell -ExecutionPolicy Bypass -File tools\create-restore-point.ps1
   ```
4. Install the sign-in plugin:
   ```
   powershell -ExecutionPolicy Bypass -File tools\install.ps1
   ```
5. Store your password (encrypted, only Windows' sign-in can read it) and make the phone's unlock key:
   ```
   tools\OmniUnlockSetup.exe
   ```
   It asks for your Windows username (press Enter for the current one) and your password (hidden as you type). At the end it shows an **unlock key** (a long line of letters and numbers) **once**.
6. Check the password was stored correctly:
   ```
   tools\OmniUnlockSetup.exe --test
   ```
   It must say **OK**.
7. On the phone: Omni-Bar › **PC Unlock** › paste the unlock key into **Unlock key** › **Save unlock key**. (To get it onto the phone, type it, or send it to yourself in a private chat and delete the message afterwards.)

### Use it

1. Lock the laptop (Win+L, or the bar's **Lock** button).
2. On the phone, open the bar and tap **Unlock** (or type `pc unlock`).
3. Confirm with your fingerprint. The laptop unlocks.

If the laptop was asleep, wake it first (open the lid or press a key); the phone waits for it.

**Good to know**
- Your password never travels over Wi-Fi. The phone only sends a signed, one-time "unlock now" request that's useless if copied.
- New fingerprint added to the phone? Paste the unlock key again (Android protects the key that way).
- Need a new key? Run `tools\OmniUnlockSetup.exe --new-key` (administrator terminal) and paste the new key on the phone.
- Changed your Windows password? Run `tools\OmniUnlockSetup.exe` again.

### If something goes wrong

| Problem | What to do |
|---|---|
| The sign-in screen works but looks odd | Use **Sign-in options** under the box to sign in with your PIN or password as usual, then do **B** or **A** below. |
| You want it off for now | **B** |
| You want it gone | **A** |
| The sign-in screen crashes or never appears | **C**, and if that fails, **D** |

**A. Remove it.** Administrator terminal, then:
```
cd C:\OmniBar-Unlock
powershell -ExecutionPolicy Bypass -File tools\uninstall.ps1
```
Restart the laptop. If the folder is gone, use these two lines instead and restart ("Unable to find the specified registry key" just means it's already gone):
```
reg delete "HKLM\SOFTWARE\Microsoft\Windows\CurrentVersion\Authentication\Credential Providers\{D56FA9F1-8595-4958-A84C-52CDE343A6D3}" /f
reg delete "HKCR\CLSID\{D56FA9F1-8595-4958-A84C-52CDE343A6D3}" /f
```

**B. Switch it off, keep it installed.** Administrator terminal:
```
reg add "HKLM\SOFTWARE\OmniBar\Unlock" /v Disabled /t REG_DWORD /d 1 /f
```
To switch it back on, run the same line with `/d 0`.

**C. Go back to the restore point.**
1. Get to the blue **Choose an option** screen: on the sign-in screen click the **Power** icon, **hold Shift** and click **Restart**. If you can't see the sign-in screen, turn the laptop on and hold the power button about 10 seconds as soon as the Windows logo shows; do this 3 times, and the 3rd time choose **Advanced options**.
2. **Troubleshoot › Advanced options › System Restore**.
3. If asked, choose your account and type your **password** (not the PIN); if asked for the **BitLocker recovery key**, type it.
4. Choose **Before Omni-Bar unlock** › Next › Finish › Yes, and wait (10–30 minutes).

**D. Last resort: remove it from the recovery Command Prompt.**
1. Get to **Choose an option** as in C, then **Troubleshoot › Advanced options › Command Prompt**.
2. Find the Windows drive: `dir C:\Windows\System32\config\SOFTWARE` (if "File Not Found", try `D:` then `E:` and use that letter below).
3. If the drive is locked by BitLocker: `manage-bde -unlock C: -RecoveryPassword <your 48-digit key>`
4. Type these lines one at a time:
   ```
   reg load HKLM\OMNI C:\Windows\System32\config\SOFTWARE
   reg delete "HKLM\OMNI\Microsoft\Windows\CurrentVersion\Authentication\Credential Providers\{D56FA9F1-8595-4958-A84C-52CDE343A6D3}" /f
   reg delete "HKLM\OMNI\Classes\CLSID\{D56FA9F1-8595-4958-A84C-52CDE343A6D3}" /f
   reg add "HKLM\OMNI\OmniBar\Unlock" /v Disabled /t REG_DWORD /d 1 /f
   reg unload HKLM\OMNI
   exit
   ```
5. Click **Continue** and sign in with your PIN. Later, run **A** to clean up.

The plugin keeps a small log (events only, never passwords) in `C:\ProgramData\OmniBar\OmniUnlock.log`.

---

## Troubleshooting

**The bar doesn't open when I double-press the volume key.**
Open Omni-Bar and check the Setup checklist is all green. If Accessibility shows as off, switch it on again (Android sometimes turns it off after an update or when a payment app switched it off).

**"Could not reach PC" / Test Beam fails.**
1. Is the tray icon next to the laptop's clock **indigo**? If it's grey, click it › **Start**. No icon? Run the setup command from [2.3](#23-run-the-one-setup-command) again.
2. Same Wi-Fi (or the laptop on the phone's hotspot)?
3. Is the laptop's Wi-Fi profile **Private** ([2.4](#24-make-sure-your-wi-fi-is-private))?
4. Windows Firewall: Start › **Allow an app through Windows Firewall** › make sure **Python** is ticked for **Private**.
5. Tap **Find my laptop**.

**"Wrong PIN".**
The phone's PIN and the laptop's PIN differ. Check the PIN in Omni-Bar › Windows 11 Bridge against the one in the laptop's tray icon menu. To change the laptop's PIN, run `python omni_windows_receiver.py --install <PIN> 8765` again with the phone's PIN, then click the tray icon › **Restart**.

**Google Pay / PhonePe says payments are blocked.**
Make sure Omni-Bar › Payments › **Turn off for payment apps** is on. If a payment app still complains, switch Omni-Bar off in **Settings › Accessibility** before paying.

**Fling doesn't react, or does the wrong thing.**
Use a short, sharp wrist snap starting and ending with a still hand. Check Omni-Bar › Fling is on and the phone is unlocked. Photos come as a screenshot? Allow photo access (**Allow all**) in Omni-Bar › Fling › Original photos.

**The laptop asks for "Update the laptop script".**
Your receiver is older than the app. Download the newest `omni_windows_receiver.py`, put it over the old one, then click the tray icon › **Restart**.

**The tray icon is missing.**
Click the **^** next to the clock; drag the Omni-Bar icon onto the taskbar if you like.

---

## Privacy and security

- **Nothing leaves your home network.** The phone talks only to your laptop, directly, over your Wi-Fi or hotspot. There are no servers, accounts, analytics or ads.
- **Every request needs your PIN.** Other devices on the same Wi-Fi can't use your receiver without it.
- **Fling and Grab text read the screen only when you ask** (a flick, or opening the bar). Nothing is recorded or stored.
- **Ghost Keyboard** never types into password boxes, and typed text is never logged.
- **PC Unlock** never sends your password: it's stored encrypted on the laptop and only Windows' sign-in can read it. The phone's unlock key lives in Android's secure key storage and works only after your fingerprint.
- The only internet request the laptop makes is when you toss a YouTube video: it asks YouTube which video has that title, so it can open the exact one.
- Omni-Bar uses Android's Accessibility service to read the screen and the volume keys. Like any app with that permission, only install it if you trust it: the full source code is right here.

---

## Uninstalling

**Phone:** long-press the Omni-Bar icon › **App info** › **Uninstall**.

**Laptop receiver:** in a Terminal in the receiver's folder:
```
python omni_windows_receiver.py --uninstall
```
It stops the receiver and removes its startup entries. Then delete the folder. (Your PIN is remembered in `%APPDATA%\Omni-Bar`; delete that folder too if you like.)

**PC Unlock:** see [A. Remove it](#if-something-goes-wrong).

---

## For developers: building from source

**Phone app** (Kotlin, Jetpack Compose):
1. Install **Android Studio** (it includes the Java and Android tools).
2. Clone this repository and open it in Android Studio.
3. Connect your phone with USB debugging on and press **Run**, or build from a terminal:
   ```
   gradlew installRelease
   ```
   A release build is signed with your own debug key unless you add a `keystore.properties` file (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`; never commit it).
4. Unit tests: `gradlew testDebugUnitTest`

**PC Unlock** (C++, Windows): install Visual Studio with **Desktop development with C++**, then:
```
powershell -ExecutionPolicy Bypass -File tools\build-unlock.ps1
```
It builds `windows\bin\OmniUnlockProvider.dll` and `tools\OmniUnlockSetup.exe` and runs the request-check test.

**Receiver:** `omni_windows_receiver.py` uses only Python's standard library. `python omni_windows_receiver.py <PIN> <PORT>` runs it in a terminal with its log visible.

**Project layout**

| Path | What |
|---|---|
| `app/` | The Android app |
| `omni_windows_receiver.py` | The laptop receiver (one file, also bundled in the app for "Share Script") |
| `windows/` | PC Unlock: the sign-in plugin, its setup tool and tests (C++) |
| `tools/` | PC Unlock: build, install, uninstall and restore-point scripts |

---

## Licence

Omni-Bar is released under the [MIT Licence](LICENSE). The bundled fonts (Inter, Google Sans Flex, Doto) are under the SIL Open Font Licence; their notices are in `app/src/main/assets/licenses/`.
