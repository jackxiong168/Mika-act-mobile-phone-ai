Put text on the clipboard so the user can paste it elsewhere. Write-only: it never reads the clipboard. Use only when the user asks to copy something.

For a PC-delivered post body, use filePath and expectedSha256 instead of text. The tool verifies the UTF-8 file and copies it locally, returning only status, length and hash. Do not read_file, extract, quote or rewrite that body to pass it back as text. Then paste using the current input method's clipboard control. A failed hash or copy means stop, not a text fallback.
