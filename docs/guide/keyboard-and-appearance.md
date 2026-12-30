# Use shortcuts and change the appearance

Find commands, navigate the desktop by keyboard and adjust colours, motion and text size.

## Find a command

1. Choose **Tools** > **Command palette** or press `Ctrl+Shift+P` (`Cmd+Shift+P` on macOS).
2. Leave the field empty to browse, or type part of a command. Unavailable commands explain what is missing.
3. Use the up and down arrows or `Page Up` and `Page Down` to choose a row. Press `Enter` to run it or `Esc` to close the palette. Clicking an available row also runs it.

| Type | Result |
| --- | --- |
| `validate` | Find validation commands for the selected invoice. |
| `#` followed by a code or name | Search bundled [Peppol code lists](peppol.md#browse-peppol-code-lists) locally. |
| `@` followed by a participant ID, company name or VAT number | Prepare a [Peppol lookup or Directory search](peppol.md). Executing the row sends the query. Typing alone sends nothing. |

To open the search panel without sending a request, run the plain **Peppol lookup** command.

## Use the menus and keyboard

On macOS, **File**, **Tools**, **About** and the language menu appear in the system menu bar. Use the application menu to quit. On Windows and Linux use **File** > **Exit**.

Use `Cmd` in place of `Ctrl` on macOS except for the two tab navigation shortcuts, which use `Ctrl` on every platform.

| Action | Shortcut |
| --- | --- |
| Choose a language | `Alt+L` |
| Print Original PDF or Visualize from XML | `Ctrl+P` |
| Open an invoice | `Ctrl+O`, or drop the file into the window |
| **New test invoice (beta)** | `Ctrl+N` |
| **Save changes** / **Save as** | `Ctrl+S` / `Ctrl+Shift+S` |
| Validate with the selected rules | `F5` or `Ctrl+Enter` |
| Next / previous view across the source and results | `Ctrl+Tab` / `Ctrl+Shift+Tab` |
| Close the selected result tab | `Ctrl+W` |
| Open or close **Peppol lookup** | `Ctrl+L` |
| Find / replace in XML | `Ctrl+F` / `Ctrl+H` |
| Next / previous match in the search field | `Enter` / `Shift+Enter` |
| Collapse / expand the XML element at the caret | `Ctrl+Shift+[` / `Ctrl+Shift+]` |
| Next / previous finding in the findings list or source XML editor | `F8` / `Shift+F8` |
| Copy a selected finding with the list focused | `Ctrl+C` |
| Increase / decrease interface size | `Ctrl+=` / `Ctrl+-` |
| Reset interface size | `Ctrl+0` |

## Choose a theme

1. Open **Tools** > **Appearance** or use the theme button in the title bar.
2. Choose **Light**, **Dark**, **Dimmed** or **Christmas**. Both controls reflect the same choice.
3. For Christmas, clear **Falling snow** in **Appearance** to stop the snow and twinkling lights.

The app respects reduced motion. For example, turning off animation effects in Windows stops transitions and falling snow. Windows High Contrast overrides the selected theme and disables the title bar theme button. The selected theme returns when High Contrast ends.

## Choose what to enlarge

| To enlarge | Where to adjust it |
| --- | --- |
| The interface | Use the keyboard shortcuts above or the palette commands **Zoom in**, **Zoom out** and **Reset zoom**. The range is 80% to 160% in ten percentage point steps. |
| XML text | Use the minus and plus controls next to the percentage in **XML**. This 75% to 200% setting applies on top of interface zoom. |
| PDF pages | Use the [page controls](open-and-view.md#navigate-pages-and-adjust-the-layout) in the PDF or rendered view. |

## Language

Open the globe menu after About (Alt+L on Windows and Linux) or search the command palette for Language. English is the default. Choose English, Français, Deutsch, Español or Nederlands. The confirmation stays in your current language. Esc cancels. Restart now uses the normal close prompts, remembers your choice and reopens the invoice. Cancelling the close keeps the previous language. Save continues the switch after a successful write. If the replacement process cannot start, the app restores the previous choice. A crash after launch leaves the new choice in place. The language also applies to the pages of Visualize from XML and of a new Factur-X / ZUGFeRD PDF. To send a PDF in another language, switch the app to it first. Invoice data, rule messages and code list entries keep their original text.

[Back to the guide](README.md)
