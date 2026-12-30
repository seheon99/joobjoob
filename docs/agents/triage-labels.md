# Triage Status

The skills speak in terms of five canonical triage roles. In this repo each role is a value of the **Status** field on the GitHub Project https://github.com/users/seheon99/projects/6 (project 6 of `seheon99`, 통합 작업 보드, shared with `seheon99/simjang-diary`), not an issue label.

| Role in mattpocock/skills | Project Status    | Meaning                                  |
| ------------------------- | ----------------- | ---------------------------------------- |
| `needs-triage`            | `Needs Triage`    | Maintainer needs to evaluate this issue  |
| `needs-info`              | `Needs Info`      | Waiting on reporter for more information |
| `ready-for-agent`         | `Ready for Agent` | Fully specified, ready for an AFK agent  |
| `ready-for-human`         | `Ready for Human` | Requires human implementation            |
| `wontfix`                 | none: close the issue as not planned | Will not be actioned  |

The board has three more Statuses of its own: `Backlog`, `Agent in Progress` (an agent has claimed the issue and is working on it) and `Done`.

When a skill says to apply a triage label (e.g. "apply the AFK-ready triage label"), set the issue's project Status to the matching value instead. Never add these roles as labels.

Manual intake: add each new or missing issue to project 6 first (`gh project item-add 6 --owner seheon99 --url <issue url>`), then set its Status (`gh project item-edit`). The `gh` account needs the `project` scope and access to the project (`seheon99` has both).

Other labels (`domain:*`, `area:*`) are ordinary labels and stay as they are.
