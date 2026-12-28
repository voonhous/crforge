"""A hook of the documentation site's build (mkdocs.yml): video attachments.

GitHub plays a video attachment in its file view when the page holds the attachment's link alone
on a line, and only then: it does not play one written as a ``video`` tag. The site's build would
show such a line as text. So the pages hold the bare link, and this hook turns it into a ``video``
tag for the site. A video then plays in both places from one line of the page.
"""

import re

# A line that is nothing but the link of a GitHub attachment.
_ATTACHMENT_LINE = re.compile(
    r"^https://github\.com/user-attachments/assets/[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$",
    re.MULTILINE,
)


def on_page_markdown(markdown, **kwargs):
    """Replaces each line that is only an attachment's link with a player of that video."""
    return _ATTACHMENT_LINE.sub(
        lambda link: f'<video src="{link.group(0)}" controls width="100%"></video>', markdown
    )
