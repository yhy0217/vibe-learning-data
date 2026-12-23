# Link-only entry routes

Writing the plan's step 1 sends you here when the platform file's **Entry route** is
link only. Every rule below is on top of the rest of Writing the plan; step numbers
refer to its Procedure.

The link is what the scenario tests, not a shortcut. Set `entry_route` only on a
scenario whose audience is in its surface's `link_audiences`; every other scenario
reaches its screen through the app, so the in-app path stays covered.

- **Where the tester starts.** Execute opens the link once `entry_state` holds, so
  `entry_state` says where the tester stands before it opens ("signed in, on the
  Orders tab"). Pick a screen that none of the surface's `link_destinations` lands on,
  so every landing check can fail: a link that may land on the home screen never
  starts there.
- **Signed in, unless the screen works logged out.** Every run starts from a cleared
  app, so a link scenario's `entry_state` says the tester is signed in, and Seed adds
  the sign-in before the link opens. Start logged out only for an audience analysis
  records as logged out. Opening a link while logged out and then signing in is out of
  reach: block its scenario, saying the run can't show whether the app keeps the link
  through sign-in.
- **The first check says where the link lands**, from the `link_destinations` entry
  whose condition the scenario meets, naming the screen by its on-screen title or
  heading: "Opening the link shows the screen headed "Your orders"". Never assert a
  landing that `link_destinations` does not record. A landing the plan can't cause,
  such as a failed request, is a blocked scenario with that reason.
- **The steps begin on the screen the link opened.** Never write opening the link as a
  step: Execute opens it between `entry_state` and the first step. A scenario that only
  checks where the link lands has `steps: []`.
- **A setting gate that moves the link** (a `link_destinations` entry whose condition is
  a setting value) earns one scenario for that branch per surface, on any one audience
  from `link_audiences`: the landing is the same for each of them, so it never splits
  again by audience or category. Its `data` keeps that audience's state even though the
  link never reaches the screen that state gates, so a broken setting would open that
  screen instead and the landing check fails. A second check says the screen the change
  adds is absent, which is what ties the scenario to that change in `coverage` (see "Account for every changed outcome" in `references/pr.md`).
  Every other link scenario, journeys and `strings` included, runs on the branch that
  opens the surface.
