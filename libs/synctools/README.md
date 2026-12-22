# synctools

The `synctools` module of [DAVx5](https://github.com/bitfireAT/davx5-ose) by bitfire web engineering
and contributors (GPL-3.0), at commit `9609d80` (2026-12-21). It maps iCalendar and vCard to
Android's calendar and contacts, and back.

The packages keep their names, so fixes can be picked by hand. Left out: everything for task and
journal apps (jtx Board, OpenTasks, tasks.org) and the tests, which run upstream.

Changed in Escale: time zones that Android does not know become the system zone with the same name or
the same rules (`SystemZoneFinder`, used by `ICalPreprocessor`), and `DatePropertyTzMapper` does not
fail on names that only contain a known zone.
