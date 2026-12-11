#!/usr/bin/env python3
"""Require the complete, freshly generated instrumentation result set."""
from pathlib import Path
from collections import Counter
import sys
import xml.etree.ElementTree as ET

expected = {
    "com.xurify.music.drive.DriveDaoTest": {
        "switchingAndDisconnectingNeverMixAccountPartitions", "folderSnapshotsSurviveFailedScanAndRejectOldRootOrAccount"},
    "com.xurify.music.drive.LibraryPersistenceTest": {
        "migrationAndPersistentCollectionsRemainAccountScoped", "folderMigrationPreservesVersionTwoCollections"},
    "com.xurify.music.playback.OfflinePersistenceTest": {
        "atomicPublicationCancellationAndOfflineReadsAreAccountScoped",
        "cacheEvictsSpansWhenConfiguredLimitShrinks",
        "resumeDeletionCoversRemovedRevisionsAndPreservesOtherAccounts",
        "deletionJournalInvalidatesWorkerBeforeAndAfterCleanup",
        "sameSizeCorruptDownloadIsNotOpened"},
    "com.xurify.music.playback.PlaybackDataSourceTest": {
        "media3SendsRangeAndPreservesRequestedBytes"},
    "com.xurify.music.ui.XurifyAppTest": {
        "disconnectedHomeOpensDriveInfoAndEmptyCollection",
        "tabNavigationRestoresSearchText",
        "playlistNavigationPlaysStoredQueueOrder",
        "folderAlbumPlaysOnlySelectedFolder",
        "miniPlayerExpandsAndCollapsesWithoutSendingAnotherPlaybackAction"},
}
reports = sorted(Path("app/build/outputs/androidTest-results/connected").rglob("TEST-*.xml"))
cases = [case for report in reports for case in ET.parse(report).getroot().iter("testcase")]
counts = Counter()
seen = Counter()
for case in cases:
    key = (case.get("classname", ""), case.get("name", ""))
    seen[key] += 1
    status = next((tag for tag in ("failure", "error", "skipped") if case.find(tag) is not None), "passed")
    counts[status] += 1
    print(f"{status.upper()}: {key[0]}#{key[1]}")
missing = sorted((cls, name) for cls, names in expected.items() for name in names if not seen[(cls, name)])
duplicates = [key for key, count in seen.items() if count > 1]
print(f"INSTRUMENTATION_TOTAL={len(cases)} PASSED={counts['passed']} FAILURES={counts['failure']} ERRORS={counts['error']} SKIPPED={counts['skipped']}")
if missing:
    print("MISSING:", missing)
if duplicates:
    print("DUPLICATES:", duplicates)
if not reports or missing or duplicates or any(counts[tag] for tag in ("failure", "error", "skipped")):
    sys.exit(1)
