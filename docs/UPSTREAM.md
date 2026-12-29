# Talking to the upstream Rnote maintainers

This is the plan for showing this port to the maintainers of the original Rnote and the draft messages for it. The repository is https://github.com/Darthph0enix7/rnote-anywhere.

## Who and where

Rnote is developed at https://github.com/flxzt/rnote by flxzt and the other maintainers named in its CONTRIBUTING.md (@flxzt, @Doublonmousse, @Kneemund).

The project uses:

- **GitHub Discussions** (https://github.com/flxzt/rnote/discussions) for announcements, questions and open ended talk. The categories include General, Q&A, Ideas, Development and Show and tell.
- **GitHub Issues** for bug reports and concrete feature requests, through the issue templates.
- **Matrix rooms** listed on the project site and README: #rnote:matrix.org for users and #rnote-dev:matrix.org for developers.

How this normally goes: the project is small and its maintainers answer in Discussions and in the existing issues. A short, honest post about a usable app gets a reaction; a large unsolicited pull request does not. So the plan is:

1. Post the introduction below as a new **Show and tell** discussion in flxzt/rnote Discussions. That category is for showing something you made; it fits better than Development (working on Rnote itself) or Q&A (asking for help).
2. Leave one short comment in the existing **Android** issue (#390) and one in the **Web Frontend** issue (#1082), both pointing at the discussion and the repository. Do not open new issues that duplicate them.
3. Wait for replies there. If the maintainers want the conversation in the developer Matrix room, continue it there.
4. Do not send the same message to every channel at once, and do not open a pull request adding the port upstream.

## What is already happening upstream (checked at the end of December 2026)

Nothing upstream is a direct replacement for this port: no pull request implements an Android or web client. Several independent projects and threads exist and should be named in the messages:

- Issue #390 **Android Version** is the main thread. It mentions the PWA/webassembly idea early on. In 2026 it collected several independent attempts:
  - SimonMter/rnote-android (announced 23 December 2026): an experimental unofficial Android port using GTK 4's Android backend, packaged with pixiewood, needs Android 12. A maintainer answered that they will look at one of its commits to cherry-pick for desktop too and encouraged pushing the GTK patches upstream.
  - KJ-Ly/Basic-Rnote-editor-Android (September 2026): a basic Android editor built on earlier work by Intranox.
  - Intranox/rnoteviewer-android: a simple Android viewer for .rnote documents.
  - A user asked in November 2026 whether Android compatibility pull requests are welcome.
- Issue #1082 **Web Frontend** is the web thread. A maintainer wrote that the interface is GTK 4 in rnote-ui and that a web UI would have to bring its own interface and connect the composition and engine crates; at that time the engine also depended on GTK and on the C++ ink stroke modeler.
- Discussions about the same wishes: #881 "web view / crossplatform view" (Q&A), #1176 "Web Version" (Development), #1127 and #1375 about iOS (maintainers say GTK on iOS is not going to happen soon), #1499 iPad. Issue #800 "Launch the app as web application" is closed.
- anyhowfeel/rnote-egui: an unofficial fork with an egui interface and extra features (artist mode, formula recognition, PDF editing, peer-to-peer drawing). Not a phone or browser client, but worth watching and a source of ideas.

This port differs from the GTK based Android attempts: it does not run GTK on Android. It uses a new Rust engine without GTK, Cairo, Pango or GLib, with native interfaces (Jetpack Compose on Android, Svelte with Canvas 2D on the web) and works on Android 10 and newer.

## Name and logo

Upstream has no written policy for the name or the logo of third party clients (the GPL covers the code). Until the maintainers answer, the port keeps a small visual difference: the ink stroke in the middle of the logo is red instead of dark grey (misc/assets/rnote-anywhere.svg). The repository name is rnote-anywhere. Both are easy to change if the maintainers prefer another name or want the original logo back.

## Draft: new discussion in Show and tell

Title: Independent web and Android clients for Rnote

> hi everyone, i have been using rnote for uni for a long time now, with my graphic tablet, but eventually i also needed an android and web client to at the very least view my notes on the way, and to write on a tablet. so for a while i tried porting the app to the web and native android, yes with AI. i ditched GTK and just cross compiled a stripped engine and implemented the UI natively.
>
> the repo is here: https://github.com/Darthph0enix7/rnote-anywhere and the first android apk is here: https://github.com/Darthph0enix7/rnote-anywhere/releases/tag/android-0.1.3 . the web app builds from the same repo, the steps are in its BUILDING.md. the desktop sources in crates/ are untouched and it reads and writes the same .rnote files.
>
> there is still some work to do, but i think it became usable. i tried to keep it similar to the desktop version, but i would like to change some things if that is respectful or necessary on those platforms, and maybe add some nice features from rnote-egui (https://github.com/anyhowfeel/rnote-egui) later, and some of my own.
>
> it is unofficial, so i gave the logo a red ink stroke and called the repo rnote-anywhere for now, both easy to change. would you be fine with the name, the logo and a link from upstream if you like it? and if you would rather have parts of the engine go upstream as small pull requests, i am happy to do that.
>
> thank you for all your efforts, big fan ;)

## Draft: very short message for Matrix

Post in the developer room (#rnote-dev:matrix.org) once; do not paste it into both rooms at the same time. Replace the discussion link before sending.

> hi! i made an unofficial web and Android client for Rnote: a new Rust engine without GTK, native UI, opens .rnote files. repo: https://github.com/Darthph0enix7/rnote-anywhere apk: https://github.com/Darthph0enix7/rnote-anywhere/releases/tag/android-0.1.3 . more in my Show and tell post: <link>. would love some feedback, and thoughts on the name and logo. thanks!

## Draft: comment in issue #390 (Android Version)

> hey all, since this is the Android thread: i have been working on an independent Android and web client for a while and wanted to leave it here in case someone wants to try it. it is built on a stripped Rust engine without GTK, so it runs on Android 10 and newer, with native Compose UI, and opens .rnote files.
>
> repo: https://github.com/Darthph0enix7/rnote-anywhere
> apk: https://github.com/Darthph0enix7/rnote-anywhere/releases/tag/android-0.1.3
> more about it in the Discussion: <link to the discussion>
>
> it is early and unofficial (red ink stroke in the logo for now), not trying to replace anything. i have seen @SimonMter's GTK based port and the other attempts here and it is cool that there are several approaches. @flxzt @Doublonmousse would you be ok with linking to it and with the name and logo? happy to change them. feedback from any of you is very welcome.

## Draft: comment in issue #1082 (Web Frontend)

> hi, just a pointer for anyone coming to this thread: i built a web client as part of an independent port. the engine is a new Rust one without GTK, compiled to WebAssembly, and the interface is Svelte with a Canvas 2D renderer. it runs in desktop and mobile browsers and opens .rnote files.
>
> repo: https://github.com/Darthph0enix7/rnote-anywhere (build steps in BUILDING.md)
> discussion: <link to the discussion>
>
> still early and unofficial, with the logo's red ink stroke for now. i would love to hear what you think. if the name or logo should be different, tell me and i will change them. @flxzt @Doublonmousse

## Draft: reply when someone recommends the GTK Android route

> yea, thanks! i checked the gtk 4 build and i agree it's the cleanest route for upstream. i'll still keep maintaining the custom versions though, since gtk 4 won't support older android devices, and i think even the core app should be installable on its own, while android and mobile in general need fundamentally different native features, feel and optimizations. so i'm keeping this as an independent project, and both routes can just exist for anyone who wants or needs one. happy to share whatever is useful!
>
> also maybe just maybe an ios version one day. i don't have any ios devices, but friends and others keep saying a good goodnotes alternative is needed, and for ios a port route like this would be needed anyway. just saying :)

## After the message

- Answer questions in the same thread and keep the tone of the original project.
- Post the discussion first, then the two issue comments with the discussion link filled in.
- If upstream later wants parts of the engine, send them as focused pull requests, one at a time, with tests.
- If upstream objects to the name or the logo, rename the project and its icon in a new release and say so in the same thread.
- Mention anyhowfeel/rnote-egui only as an idea source; do not take features from it without checking its license and authors.
