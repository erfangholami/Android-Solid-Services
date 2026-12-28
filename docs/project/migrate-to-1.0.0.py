#!/usr/bin/env python3
"""Changes the names of Android Solid Services 0.8 into the names of Solid Services 1.0.0.

    python3 migrate-to-1.0.0.py path/to/your/project            shows what it will change
    python3 migrate-to-1.0.0.py path/to/your/project --write    changes the files

The script changes the packages in Kotlin, Java, XML and R8 files. It does not change your build files: at the end it
tells you which artifacts your code needs. Commit your work before you use --write, then read the difference.

The guide: https://androidsolidservices.erfangholami.com/latest/project/upgrading/
"""

import os
import re
import sys

OLD = "com.erfangholami.androidsolidservices"
NEW = "com.erfangholami.solidservices"
VERSION = "1.0.0"

# Old package -> new package, without the common part at the start.
PACKAGES = {
    "api.auth": "auth",
    "api.datamodule": "datamodule",
    "api.datamodule.contacts": "contacts",
    "api.datamodule.tickets": "tickets",
    "api.notifications": "sharing.notifications",
    "api.resource": "resources",
    "api.sharing": "sharing",
    "client": "client",
    "client.sdk": "client",
    "client.ui": "compose",
    "host": "host",
    "host.access": "host.access",
    "host.authorize": "host.authorize",
    "host.binder": "host.binder",
    "host.dispatch": "host.dispatch",
    "host.grant": "host.grant",
    "shared.host": "ipc",
    "shared.http": "core.http",
    "shared.ipc": "ipc",
    "shared.model.access": "core.access",
    "shared.model.auth": "ipc",
    "shared.model.contacts": "contacts.model",
    "shared.model.datamodule": "datamodule",
    "shared.model.grant": "ipc.grant",
    "shared.model.profile": "auth",
    "shared.model.resource": "core.resource",
    "shared.model.sharing": "sharing.model",
    "shared.model.tickets": "tickets.model",
    "shared.model.typeindex": "core.typeindex",
    "shared.rdf.contacts": "contacts.model.rdf",
    "shared.rdf.patch": "core.rdf",
    "shared.rdf.sharing": "sharing.model.rdf",
    "shared.rdf.tickets": "tickets.model.rdf",
    "shared.result": "core.result",
    "shared.telemetry": "core.telemetry",
    "shared.util": "core.util",
    "shared.vocab": "core.vocab",
}

# These declarations went to another package than the rest of their old package.
DECLARATIONS = {
    "api.auth.SolidSession": "http",
    "api.notifications.NotificationTransport": "notifications",
    "api.notifications.RawNotification": "notifications",
    "api.resource.StreamingResource": "http",
    "shared.model.contacts.CONTACTS_DIRECTORY_SUFFIX": "contacts",
    "shared.model.contacts.CONTACTS_SEGMENT": "contacts",
    "shared.model.contacts.GROUPS_FILE_NAME": "contacts",
    "shared.model.contacts.GROUP_DIRECTORY_SUFFIX": "contacts",
    "shared.model.contacts.INDEX_FILE_NAME": "contacts",
    "shared.model.contacts.PEOPLE_DIRECTORY_SUFFIX": "contacts",
    "shared.model.contacts.PEOPLE_FILE_NAME": "contacts",
    "shared.model.datamodule.DataModuleId": "ipc.grant",
    "shared.model.profile.WebId": "core.profile",
    "shared.model.resource.AccessProbe": "core.access",
    "shared.model.resource.RdfQuad": "rdf",
    "shared.model.sharing.ShareMode": "core.access",
    "shared.model.sharing.ShareReceiver": "core.access",
    "shared.model.tickets.TICKETS_DIRECTORY_SUFFIX": "tickets",
    "shared.model.tickets.TICKETS_INDEX_NAME": "tickets",
    "shared.model.tickets.TICKETS_SEGMENT": "tickets",
    "shared.model.tickets.TICKET_DOCUMENT_NAME": "tickets",
    "shared.model.tickets.TICKET_FRAGMENT": "tickets",
    "shared.result.ExceptionsErrorCode": "ipc",
    "shared.vocab.ShareNotificationVocabulary": "sharing.model",
    "shared.vocab.ShareVocabulary": "sharing.model",
    "shared.vocab.SolidShareNotificationVocabulary": "sharing.model",
    "shared.vocab.SolidShareVocabulary": "sharing.model",
}

# These declarations are gone. You must change your code.
GONE = {
    "api.exceptions.SharingException": "Read the error of the SolidResult. Its type is SolidError.",
    "api.exceptions.toSharingErrorCode": "Read the error of the SolidResult. Its type is SolidError.",
    "api.exceptions.toSolidError": "Read the error of the SolidResult. Its type is SolidError.",
    "shared.model.contacts.addressBookUriForContact": "Keep the address of the book next to the contact.",
    "shared.util.encodeUri": "Use core.util.encodeIri. It takes and returns a String.",
    "shared.util.encodeUriString": "Use core.util.encodeIri. It takes and returns a String.",
}

# Module -> the modules that it brings with it.
BRINGS = {
    "rdf-core": [],
    "core": ["rdf-core"],
    "http": ["core"],
    "auth": ["http"],
    "resources": ["http"],
    "notifications": ["resources"],
    "datamodule": ["resources"],
    "sharing-model": ["core"],
    "sharing": ["sharing-model", "notifications"],
    "contacts-model": ["core"],
    "contacts": ["contacts-model", "datamodule"],
    "tickets-model": ["core"],
    "tickets": ["tickets-model", "datamodule"],
    "ipc": ["sharing-model", "contacts-model", "tickets-model"],
    "client": ["ipc"],
    "host": ["auth", "sharing", "contacts", "tickets", "ipc"],
    "compose": [],
}

SOURCES = (".kt", ".java", ".xml", ".pro")
BUILD_FILES = (".kts", ".gradle", ".toml")
SKIPPED_FOLDERS = {"build", ".git", ".gradle", ".idea", ".kotlin", "node_modules"}

NAME = re.compile(re.escape(OLD) + r"((?:\.[A-Za-z_][A-Za-z0-9_]*)+)(\.\*)?")
IMPORT = re.compile(r"^(import\s+(?:static\s+)?)(\S+?)(;?\s*(?:as\s+\w+)?\s*)$")
PACKAGE = re.compile(r"^\s*package\s+([\w.]+)", re.MULTILINE)
ARTIFACT = re.compile(re.escape(OLD) + r"(?![.\w])")


def new_name(parts):
    """Returns the new name of `shared.model.resource.WebId.Companion`, given as a list, or None."""
    for end in range(len(parts), 0, -1):
        package = ".".join(parts[:end])
        if package in PACKAGES:
            rest = parts[end:]
            place = DECLARATIONS.get(".".join([package] + rest[:1]), PACKAGES[package])
            return ".".join([NEW, place] + rest)
    if parts[0] in ("action", "extra"):
        return ".".join([NEW] + parts)
    return None


def targets_of_wildcard(package):
    places = {PACKAGES[package]}
    places.update(place for name, place in DECLARATIONS.items() if name.rpartition(".")[0] == package)
    return sorted(places)


def migrate_line(line, own_packages, problem):
    hit = IMPORT.match(line)
    if hit and hit[2].startswith(OLD + ".") and hit[2].endswith(".*"):
        package = hit[2][len(OLD) + 1 : -2]
        if package in PACKAGES:
            return [f"{hit[1]}{NEW}.{place}.*{hit[3]}" for place in targets_of_wildcard(package)]
        problem(f"unknown package {package}")
        return [line]

    def replace(match):
        if any((OLD + match[1] + ".").startswith(own + ".") for own in own_packages):
            return match[0]
        parts = match[1].split(".")[1:]
        for end in range(len(parts), 0, -1):
            name = ".".join(parts[:end])
            if name in GONE:
                problem(f"{name} is gone. {GONE[name]}")
                return match[0]
        name = new_name(parts)
        if name is None:
            problem(f"unknown name {OLD}{match[1]}")
            return match[0]
        return name + (match[2] or "")

    return [NAME.sub(replace, line)]


def sorted_imports(lines, were_sorted):
    """Sorts the imports again, when they were in order before."""
    at = [i for i, line in enumerate(lines) if IMPORT.match(line)]
    if not at or not were_sorted or at[-1] - at[0] + 1 != len(at):
        return lines
    return lines[: at[0]] + sorted(set(lines[at[0] : at[-1] + 1])) + lines[at[-1] + 1 :]


def migrate(text, path, own_packages, problems):
    old_lines = text.split("\n")
    imports = [line for line in old_lines if IMPORT.match(line)]
    lines = []
    for number, line in enumerate(old_lines, 1):
        lines += migrate_line(line, own_packages, lambda what, n=number: problems.append(f"{path}:{n}: {what}"))
    return "\n".join(sorted_imports(lines, imports == sorted(imports)))


def modules_in(text):
    found = set()
    for name in re.findall(re.escape(NEW) + r"\.([a-z][A-Za-z0-9_.]*)", text):
        fits = [m for m in BRINGS if (name + ".").startswith(m.removesuffix("-core").replace("-", ".") + ".")]
        if fits:
            found.add(max(fits, key=len))
    return found


def brought_by(module):
    return {other for direct in BRINGS[module] for other in {direct} | brought_by(direct)}


def files_of(root):
    """Gives the path and the text of each file that the script knows."""
    for folder, folders, files in os.walk(root):
        folders[:] = sorted(f for f in folders if f not in SKIPPED_FOLDERS)
        for file in sorted(f for f in files if f.endswith(SOURCES + BUILD_FILES)):
            path = os.path.join(folder, file)
            with open(path, encoding="utf-8", newline="") as source:
                yield path, source.read()


def main():
    arguments = [a for a in sys.argv[1:] if a != "--write"]
    if len(arguments) != 1 or not os.path.isdir(arguments[0]):
        sys.exit(__doc__)
    root, write = arguments[0], "--write" in sys.argv
    changed, problems, modules, build_lines = [], [], set(), []

    own_packages = {name for _, text in files_of(root) for name in PACKAGE.findall(text)}

    for path, text in files_of(root):
        shown = os.path.relpath(path, root)
        if path.endswith(BUILD_FILES):
            build_lines += [f"{shown}:{n}: {l.strip()}" for n, l in enumerate(text.split("\n"), 1) if ARTIFACT.search(l)]
            continue
        migrated = migrate(text, shown, own_packages, problems) if OLD in text else text
        if migrated != text:
            changed.append(shown)
            if write:
                with open(path, "w", encoding="utf-8", newline="") as target:
                    target.write(migrated)
        modules |= modules_in(migrated)

    print(f"{'Changed' if write else 'Will change'}: {len(changed)} files")
    print("\n".join(f"  {path}" for path in changed))
    if problems:
        print("\nChange these places by hand:")
        print("\n".join(f"  {p}" for p in problems))
    if build_lines:
        print("\nYour build files name the old version here:")
        print("\n".join(f"  {l}" for l in build_lines))
    direct = sorted(m for m in modules if not any(m in brought_by(other) for other in modules))
    if direct:
        print("\nYour code needs these artifacts. Each one brings the others that it needs:")
        print(f'  implementation(platform("{NEW}:bom:{VERSION}"))')
        print("\n".join(f'  implementation("{NEW}:{m}")' for m in direct))
    if not write:
        print("\nNothing changed yet. Add --write to change the files.")


if __name__ == "__main__":
    main()
