package com.winlator.core;

import org.junit.Test;
import java.io.IOException;
import static org.junit.Assert.*;

public class RuntimePackageInstallerTest {
    @Test
    public void acceptsEntryAtConfiguredLimits() throws Exception {
        assertEquals(RuntimePackageInstaller.MAX_ENTRY_BYTES,
                RuntimePackageInstaller.validateArchiveLimits(1,
                        RuntimePackageInstaller.MAX_ENTRY_BYTES, 0));
    }

    @Test(expected = IOException.class)
    public void rejectsTooManyArchiveEntries() throws Exception {
        RuntimePackageInstaller.validateArchiveLimits(
                RuntimePackageInstaller.MAX_ARCHIVE_ENTRIES + 1, 0, 0);
    }

    @Test(expected = IOException.class)
    public void rejectsOversizedSingleEntry() throws Exception {
        RuntimePackageInstaller.validateArchiveLimits(1,
                RuntimePackageInstaller.MAX_ENTRY_BYTES + 1, 0);
    }

    @Test(expected = IOException.class)
    public void rejectsTotalExtractionLimitWithoutOverflow() throws Exception {
        RuntimePackageInstaller.validateArchiveLimits(2, 1,
                RuntimePackageInstaller.MAX_TOTAL_EXTRACTED_BYTES);
    }

    @Test(expected = IOException.class)
    public void rejectsNegativeOrOverflowedAccounting() throws Exception {
        RuntimePackageInstaller.validateArchiveLimits(1, Long.MAX_VALUE, 1);
    }

    @Test
    public void allowsMultipleEntriesWithinAggregateLimit() throws Exception {
        long first = RuntimePackageInstaller.validateArchiveLimits(1, 1024, 0);
        long second = RuntimePackageInstaller.validateArchiveLimits(2, 2048, first);
        assertEquals(3072, second);
    }
}
