package com.tacz.guns.client.renderer.item.drop;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DropShapeTest {
    @Test
    void findsTheLongAndTheFlatSide() {
        // As a gun stands in its model: long in z, flat in x.
        DropShape gun = new DropShape(-0.05f, 1.0f, -0.4f, 0.05f, 1.3f, 0.6f, 1.2f);
        assertEquals(0.6f, gun.length, 1.0e-6f);
        assertEquals(0.18f, gun.width, 1.0e-6f);
        assertEquals(0.06f, gun.thickness, 1.0e-6f);
        assertEquals(1.15f, gun.center.y, 1.0e-6f);
        assertEquals(0.1f, gun.center.z, 1.0e-6f);
    }

    @Test
    void turnsTheLengthAlongAndTheFlatSideUp() {
        for (DropShape shape : new DropShape[]{new DropShape(0, 0, 0, 0.1f, 0.3f, 1.0f, 1), new DropShape(0, 0, 0, 1.0f, 0.3f, 0.1f, 1),
                new DropShape(0, 0, 0, 0.3f, 1.0f, 0.1f, 1), new DropShape(0, 0, 0, 0.2f, 0.2f, 0.2f, 1)}) {
            Vector3f along = new Vector3f(0.6f, 0.0f, 0.8f);
            Quaternionf turn = shape.turned(along, new Vector3f(0, 1, 0), new Quaternionf());
            assertEquals(1.0f, turn.lengthSquared(), 1.0e-4f);
            // Lying flat it reaches only half its thickness below the middle, standing on its end half its length.
            assertEquals(shape.thickness, shape.below(along, new Vector3f(0, 1, 0)), 1.0e-5f);
            assertEquals(shape.length, shape.below(new Vector3f(0, 1, 0), new Vector3f(1, 0, 0)), 1.0e-5f);
        }
        DropShape gun = new DropShape(-0.05f, 1.0f, -0.4f, 0.05f, 1.3f, 0.6f, 1.0f);
        Quaternionf turn = gun.turned(new Vector3f(1, 0, 0), new Vector3f(0, 1, 0), new Quaternionf());
        assertEquals(1.0f, turn.transform(new Vector3f(0, 0, 1)).x, 1.0e-5f);
        assertEquals(1.0f, turn.transform(new Vector3f(1, 0, 0)).y, 1.0e-5f);
    }
}
