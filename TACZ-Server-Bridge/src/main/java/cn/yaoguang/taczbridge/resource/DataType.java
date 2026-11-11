package cn.yaoguang.taczbridge.resource;

/**
 * Data types that need to be synced to client
 * Must match the ordinal order of com.tacz.guns.resource.network.DataType
 */
public enum DataType {
    GUN_DATA,           // 0
    ATTACHMENT_DATA,    // 1
    AMMO_INDEX,         // 2
    GUN_INDEX,          // 3
    ATTACHMENT_INDEX,   // 4
    RECIPES,            // 5
    RECIPE_FILTER,      // 6
    ATTACHMENT_TAGS,    // 7
    ALLOW_ATTACHMENT_TAGS, // 8
    BLOCK_DATA,         // 9
    BLOCK_INDEX,        // 10
    MELEE_INDEX,        // 11
    THROWABLE_INDEX     // 12
}
