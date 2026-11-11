package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoomDraft;

/**
 * Chooses the starting draft when an admin begins editing. A leftover
 * {@code map-drafts} file must not overwrite a newer published template.
 */
public final class DraftSelection {
    private DraftSelection() {}

    public static RoomDraft choose(RoomDraft fileDraft, RoomDraft published, String id, String world) {
        if (published != null) {
            if (isContinuation(fileDraft, published)) return fileDraft;
            return published;
        }
        if (isOrphanFromDeletedPublish(fileDraft)) return new RoomDraft(id, world);
        if (fileDraft != null) return fileDraft;
        return new RoomDraft(id, world);
    }

    public static boolean isContinuation(RoomDraft fileDraft, RoomDraft published) {
        if (fileDraft == null || published == null) return false;
        String basedOn = fileDraft.basedOnFingerprint();
        return basedOn != null && !basedOn.isBlank()
                && basedOn.equals(published.geometryFingerprint());
    }

    /**
     * A leftover file that still remembers a published fingerprint after the
     * SQL template was deleted. Reusing it republishes the first version.
     */
    public static boolean isOrphanFromDeletedPublish(RoomDraft fileDraft) {
        if (fileDraft == null) return false;
        String basedOn = fileDraft.basedOnFingerprint();
        return basedOn != null && !basedOn.isBlank();
    }
}
