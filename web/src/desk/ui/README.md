# Desk building blocks

Pieces of the approved Handover Desk screens. Use them instead of repeating colours and sizes; the
colours are tokens in `src/index.css` (`bg-canvas`, `text-ink-soft`, `bg-orange`, `bg-blue-50` ...).

| Piece                                  | Use                                                                                                                                                                                                                                                                                    |
| -------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `PageTitle`                            | The large sentence at the top; `sub`, and the actions as children. Sets the tab name (`tab` when it differs).                                                                                                                                                                          |
| `Button`, `ButtonLink`, `IconButton`   | `look`: `main` (one orange action per page), `blue`, `soft`, `quiet`; on blue `white` and `deep`; on orange or pale panels `dark` and `outline`; `danger`. `size`: `sm` 44 px, `md` 48, `lg` 62. `busy` blocks a second press. `ButtonLink` takes `to` (a page) or `href` (`mailto:`). |
| `Tag`                                  | A short state. `tone`: `late`, `soon`, `calm`, `ok`, `warn`, `plain`.                                                                                                                                                                                                                  |
| `Avatar`                               | Initials; decorative, so print the name as well. `me` for the signed-in person.                                                                                                                                                                                                        |
| `Panel`                                | A rounded surface with `tone`, `title`, `action`; `bare` without padding.                                                                                                                                                                                                              |
| `FilterTabs`                           | Filters over a list (`tabs`, `value`, `onChange`, `size`, `on`).                                                                                                                                                                                                                       |
| `SearchField`                          | Search box with a clear button; `label` is read out.                                                                                                                                                                                                                                   |
| `Thread`                               | The line between two people with the item on it: `from`, `to`, `item`, `size`, `tone`, `at` (0 to 1). Decorative, so the text must say the same.                                                                                                                                       |
| `ConditionScale`, `ConditionPicker`    | Before and after on one scale; choosing a condition.                                                                                                                                                                                                                                   |
| `Dialog`                               | Native modal: focus trap, Escape, backdrop; a sheet from below on a phone; `side="right"` for longer forms. `onSubmit` makes it a form. `locked` while saving. Put buttons in `footer`.                                                                                                |
| `TextField`, `TextArea`, `SelectField` | Labelled fields with `hint`, `error`, `optional`. `onChange` gets the value. `type="date"` works.                                                                                                                                                                                      |
| `MessageDialog`                        | Opens the user's mail program and notes "Reminder prepared" (rule 7 in docs/desk.md).                                                                                                                                                                                                  |
| `ExtendDialog`                         | A new last day for a loan.                                                                                                                                                                                                                                                             |
| `Notice`, `ErrorNotice`, `EmptyState`  | Offline, failed to load, nothing here yet.                                                                                                                                                                                                                                             |
| `ItemArt`, `Glyph`                     | Picture of an item by category and name; line icons.                                                                                                                                                                                                                                   |
| `useToast`                             | One message with an optional action. `run` already uses it.                                                                                                                                                                                                                            |

## Data

A page of the Desk sits under `<DeskGate>` and calls `useDesk()`:

```tsx
const { data, api, organizationId, canManage, run, reload } = useDesk();
const result = await run(() => api.moveLoan(loan.id, 'approved'), {
  done: 'Approved for Daniel',
  undo: () => api.moveLoan(loan.id, 'asked'),
});
if (result.ok) close();
```

`run` never throws. It refreshes the data, then shows the message or a friendly error; with
`quiet: true` the page shows `result.error` itself.

`people.ts` has names, initials and links (`partyOf`, `profileHref`). Counting and sentences for
Today and People are in `derive.ts`.

## Links between pages

`/requests?request=<loanId>` and `/requests?new=1`, `/loans?loan=<loanId>` and `/loans?new=1`,
`/journeys?journey=<id>` and `/journeys?new=leaver` or `joiner`, `/repairs?case=<id>` and
`/repairs?new=1` (also `&asset=<id>`), `/people/staff|contact|company/<id>`, `/items/<id>`.

## Sample data

`VITE_DEMO=1 npm run dev` needs no server. Add `?demo=empty`, `?demo=member` or `?demo=long` once
to see an empty organization, a member or very long names in this tab; `?demo=sample` goes back.
In tests: `renderDesk(<Page />)` from `src/test/renderDesk.tsx`.
