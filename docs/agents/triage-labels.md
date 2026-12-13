# Triage Status

The skills speak in terms of five canonical triage roles. In this repo each role is a value of the **Status** field on the GitHub Project https://github.com/users/seheon99/projects/4 (project 4 of `seheon99`, 줍줍, not linked to the repo), not an issue label.

| Role in mattpocock/skills | Project Status    | Meaning                                  |
| ------------------------- | ----------------- | ---------------------------------------- |
| `needs-triage`            | `Needs Triage`    | Maintainer needs to evaluate this issue  |
| `needs-info`              | `Needs Info`      | Waiting on reporter for more information |
| `ready-for-agent`         | `Ready for Agent` | Fully specified, ready for an AFK agent  |
| `ready-for-human`         | `Ready for Human` | Requires human implementation            |
| `wontfix`                 | none: close the issue as not planned | Will not be actioned  |

The board has three more Statuses of its own: `Backlog`, `Agent in Progress` (an agent has claimed the issue and is working on it) and `Done`.

When a skill says to apply a triage label (e.g. "apply the AFK-ready triage label"), set the issue's project Status to the matching value instead. Never add these roles as labels: an issue not yet on the project is added to it first (`gh project item-add 4 --owner seheon99 --url <issue url>`), then its Status is set (`gh project item-edit`). The `gh` account needs the `project` scope and access to the project (`seheon99` has both).

Other labels (`domain:*`, `area:*`) are ordinary labels and stay as they are.
