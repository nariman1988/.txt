package com.immortalmgs.txtvault;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;

/** Native regression tests for the portable vault formats. */
public class VaultTextTest {
    @Test
    public void readableExportRoundTripsQuotedValuesAndFieldOrder() throws Exception {
        VaultEntry entry = new VaultEntry("Example \"site\" -> old", "p@ss word\nnext");
        entry.accountLabel = "Work account";
        entry.url = "https://example.com";
        entry.fields.add(new VaultEntry.Field("Email", "person@example.com"));
        entry.fields.add(new VaultEntry.Field("Username", "work user"));
        entry.notes = "line one\nline two";
        List<VaultEntry> entries = new ArrayList<>();
        entries.add(entry);

        List<VaultEntry> parsed = VaultText.parse(VaultText.toReadableText(entries));

        assertEquals(1, parsed.size());
        VaultEntry actual = parsed.get(0);
        assertEquals(entry.site, actual.site);
        assertEquals(entry.password, actual.password);
        assertEquals(entry.accountLabel, actual.accountLabel);
        assertEquals(entry.url, actual.url);
        assertEquals(entry.notes, actual.notes);
        assertEquals(2, actual.fields.size());
        assertEquals("Email", actual.fields.get(0).label);
        assertEquals("person@example.com", actual.fields.get(0).value);
        assertEquals("Username", actual.fields.get(1).label);
        assertEquals("work user", actual.fields.get(1).value);
    }

    @Test
    public void jsonExportRoundTripsEntries() throws Exception {
        VaultEntry entry = new VaultEntry("JSON site", "json password");
        entry.accountLabel = "JSON account";
        entry.fields.add(new VaultEntry.Field("Custom", "custom value"));
        List<VaultEntry> entries = new ArrayList<>();
        entries.add(entry);

        List<VaultEntry> parsed = VaultText.parse(VaultText.toJson(entries));

        assertEquals(1, parsed.size());
        assertEquals(entry.id, parsed.get(0).id);
        assertEquals(entry.site, parsed.get(0).site);
        assertEquals(entry.password, parsed.get(0).password);
        assertEquals("Custom", parsed.get(0).fields.get(0).label);
        assertEquals("custom value", parsed.get(0).fields.get(0).value);
    }

    @Test
    public void legacyLabelValuesAndIndentedDetailsAreImported() throws Exception {
        String source = "Example \"Email=person@example.com\" \"Username=work user\" -> secret\n"
                + "  Phone: 123\n";

        List<VaultEntry> parsed = VaultText.parse(source);

        assertEquals(1, parsed.size());
        VaultEntry entry = parsed.get(0);
        assertEquals("Example", entry.site);
        assertEquals("secret", entry.password);
        assertEquals(3, entry.fields.size());
        assertEquals("Email", entry.fields.get(0).label);
        assertEquals("person@example.com", entry.fields.get(0).value);
        assertEquals("Username", entry.fields.get(1).label);
        assertEquals("work user", entry.fields.get(1).value);
        assertEquals("Phone", entry.fields.get(2).label);
        assertEquals("123", entry.fields.get(2).value);
    }
}
