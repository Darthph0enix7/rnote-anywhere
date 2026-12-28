# Contacting the upstream Rnote maintainers

This is the plan for presenting the port to the maintainers of the original Rnote. It is kept here so that the message and the facts behind it are easy to find.

## Who and where

Rnote is developed at https://github.com/flxzt/rnote by flxzt and the other maintainers named in its CONTRIBUTING.md (@flxzt, @Doublonmousse, @Kneemund).

The project uses:

- **GitHub Discussions** (https://github.com/flxzt/rnote/discussions) for announcements, questions and open ended talk. It has categories such as General, Q&A, Ideas, Development and Show and tell.
- **GitHub Issues** for bug reports and concrete feature requests, through the issue templates. This is not the place for support of this port.
- **Matrix rooms** listed on the project site and README: #rnote:matrix.org for users and #rnote-dev:matrix.org for developers.

There are already upstream threads about ports:

- issue #390 "Android Version" (open, also discusses the web)
- issue #1082 "Web Frontend" (open, labeled discussion)
- issue #836 "Android Port" (closed as a duplicate of #390)

No document from upstream states a policy on the Rnote name or logo for derivatives. The code is under the GPL-3.0-or-later; that license covers the code, so the name and logo are best asked about in the message.

## How this normally works

Upstream maintainers usually hear about a project like this in one of three ways:

1. A short post in **Show and tell** or **Development** in GitHub Discussions, with the repository and a release link. This is the most natural place for "here is a port, would you like to link to it".
2. A short comment in the **existing** Android (#390) or Web Frontend (#1082) issue, where the topic is already discussed. Do not open new issues that duplicate them.
3. A message in the **developer Matrix room** for a quick, informal conversation.

It works best to post once, in one place, and keep it short and concrete: what exists, what it is built on, where it is, and one clear question. Then wait for reactions there instead of sending the same message to every channel. Maintainers are more likely to answer a matter of fact message about a usable app than a request to merge a large codebase. A pull request that adds the whole port to upstream is not expected and should not be opened on our own.

## What the message asks

- To show the port and its repository and release.
- Whether upstream would like to link to it, for example from the README, the Discussions or the issues above.
- Whether the use of the Rnote name and logo is fine, credited to the original project.
- Whether they have a preferred way for engine fixes or improvements to go upstream as pull requests.
- To make clear this is an independent project and not asking them to adopt or maintain it.

## Draft message

Title: Independent web and Android apps built on a new Rust engine

> Hi,
>
> I have been working on an independent port of Rnote to the browser and to Android and would like to show it to you and ask how you would like it to sit next to the original app.
>
> Repository: https://github.com/Darthph0enix7/rnote-v2 (GPL-3.0-or-later). The Android app has a first APK in the releases and the web app builds from the same repository. Both use a new Rust engine derived from rnote-compose and rnote-engine 0.14.2. It draws through plain draw lists so the apps can render with their own canvas, and it reads and writes .rnote files. The desktop sources in crates/ are unchanged.
>
> I have seen issues #390 and #1082 about Android and web frontends and I am happy to continue the conversation there or in a Discussion. I am not asking you to adopt or maintain this port. Is a link from upstream something you would consider? Are you happy with the port using the Rnote name and logo, credited to the original project? If you have a preferred way for engine fixes to go upstream, I can send them as pull requests.
>
> Thank you for Rnote.

Before posting, fill in the exact release link and check that the release is public.

## After the message

- Answer questions in the same thread and keep the tone of the original project.
- Keep this repository independent. If upstream later wants parts of the engine, send them as focused pull requests, one at a time, with tests.
- If upstream objects to the name or logo, rename the project and its icon in a new release and say so in the same thread.
