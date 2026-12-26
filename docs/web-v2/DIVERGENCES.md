# Web v2: intended differences from desktop Rnote

Every place where we deliberately behave differently from upstream 0.14.2. Anything not listed here should match, and a mismatch is a bug.

## Upstream problems we fix

| Area | Upstream | Ours |
|---|---|---|
| Undo | After an undo, an action that changes nothing is compared with the newest entry instead of the current one. It then discards the redo steps | Compared with the current entry, so redo survives |
| Undo | Rebuilds the search index and redraws every stroke | Only strokes that differ are updated |
| Splitting eraser | Copies every visible stroke, including ones it does not touch | Copies only strokes that are hit |
| Eraser | Erases only at the reported pen positions, so fast movements leave gaps | Erases along the whole movement |
| Selection rectangle | Ends at the second to last pen position, so it lags behind the pen | Ends at the pen |
| Search index | Updating one stroke searches the whole index | Constant-time lookup of the old position |
| Duplicate | The copy moves to the default layer, so a copied highlighter covers ink | The copy keeps its layer |
| Text formatting | Setting one attribute on a range removes other attributes that overlap it | Other attributes stay |
| Text formatting | Deleting or replacing text can shift formats onto the wrong characters | Formats stay with their text |
| Text cursor | With characters outside of ASCII, End can stop at the wrong place; at a wrapped line it jumps to the next one | Stays at the end of the line |
| Text shortcuts | On Macs, the same keys as on Linux | The usual Mac keys for words, lines and the whole text |
| Xournal++ import | Yellow strokes become almost white. One unreadable image or stroke is dropped without a message. A file without pages gives an invalid page size | Yellow is yellow, what was left out is reported, and a file without pages is an error |
| Xournal++ export | Translucent strokes become opaque pen strokes, dots are lost | They become highlighter strokes, dots are kept |
| Unsupported styles | A rough pen stroke or a textured shape in a file crashes the app | Drawn as a smooth stroke of the same width and colour |
| Mirrored scaling | Scaling by a negative factor on one axis makes the stroke width invalid | The size of the factor is used |

## Our own additions

Agreed with Adam. Not implemented yet: flat brush ends, and the fixed order for constraints, which comes with the shape tools. See [ARCHITECTURE_PROPOSAL.md](ARCHITECTURE_PROPOSAL.md), section 6.

- Heavy Oil Bristles brush, an option of the textured style. The default is upstream's dots. Stored as Rnote's textured style plus a `texture` field on the stroke. Desktop ignores the field, draws its dots, and drops the field when it saves.
- Optional flat ends for brush strokes, stored in an extra field.
- Adjustable background line thickness (`pattern_width`), stored in an extra field.
- Pages narrower than the view are centred horizontally (fixed and continuous layouts).
- The curved brush keeps its final point, which desktop drops.
- Constraint ties are resolved in a fixed order.
- An unfinished stroke is dropped when a second finger turns the touch into a gesture. Desktop keeps it.
- Bold, italic and reset in the typewriter bar also apply to text typed afterwards. On desktop they only change selected text.
- The emoji picker offers single emoji. Families, skin tones and flags are left out, because the bundled font draws them in parts.
- The second side button of a pen always moves the page, so its shortcut setting has no effect. Desktop switches to the selector by default.
- Pinch zoom stays available while drawing with a finger is on. Desktop turns it off.
- Text tool: a click outside of the edited text closes it and starts the next one. Desktop needs a second click and loses what is typed before it.
- Text tool: after undoing the first word of a new text, the cursor stays there and typing goes on. Desktop closes the text and loses what is typed next.
- Text tool: typing into an existing text is a change of its own. Desktop merges it into the change before it, so one undo removes both.
- Workspace dialog, "Open Workspace Folder" and the directory row: a web page never learns the path of a folder, only its name. The directory row shows the folder's name (a private workspace shows "In this browser"). "Open Workspace Folder" in the folder menu picks a folder on the computer and adds it as a workspace (or selects the workspace that already has it), where desktop opens the system file manager. A private workspace can only be switched to a folder while it is empty, and the directory button is disabled when the browser has no folder picker (Chrome, Edge and Brave have it).
- Workspace file list: the menu wording is the desktop's ("Create new Folder", "Open Workspace Folder"); a picked folder changes the workspace only when Apply is pressed, and Cancel changes nothing.
