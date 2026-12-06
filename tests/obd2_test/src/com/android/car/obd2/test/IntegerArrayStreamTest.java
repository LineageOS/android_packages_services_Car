/*
 * Copyright (C) 2017 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.car.obd2.test;

import static com.google.common.truth.Truth.assertThat;

import com.android.car.obd2.IntegerArrayStream;

import org.junit.Test;

/** Tests for IntegerArrayStream */
public class IntegerArrayStreamTest {
    private static int[] DATA_SET = new int[] {1, 2, 3, 4, 5, 6};

    @Test
    public void testPeekConsume() {
        IntegerArrayStream stream = new IntegerArrayStream(DATA_SET);
        assertThat(stream.peek()).isEqualTo(1);
        assertThat(stream.consume()).isEqualTo(1);
        assertThat(stream.peek()).isEqualTo(2);
        assertThat(stream.consume()).isEqualTo(2);
    }

    @Test
    public void testResidualLength() {
        IntegerArrayStream stream = new IntegerArrayStream(DATA_SET);
        assertThat(stream.residualLength()).isEqualTo(DATA_SET.length);
        stream.consume();
        assertThat(stream.residualLength()).isEqualTo(DATA_SET.length - 1);
    }

    @Test
    public void testHasAtLeast() {
        IntegerArrayStream stream = new IntegerArrayStream(DATA_SET);
        assertThat(stream.hasAtLeast(1)).isTrue();
        assertThat(stream.hasAtLeast(DATA_SET.length)).isTrue();
        assertThat(stream.hasAtLeast(100)).isFalse();
        assertThat((boolean) stream.hasAtLeast(1, theStream -> true)).isTrue();
        assertThat((boolean) stream.hasAtLeast(
                100, theStream -> true, theStream -> false)).isFalse();
    }

    @Test
    public void testExpect() {
        IntegerArrayStream stream = new IntegerArrayStream(DATA_SET);
        assertThat(stream.expect(1, 2, 3)).isTrue();
        assertThat(stream.expect(4, 6)).isFalse();
        assertThat(stream.peek()).isEqualTo(5);
    }

    @Test
    public void testIsEmpty() {
        IntegerArrayStream stream = new IntegerArrayStream(DATA_SET);
        assertThat(stream.isEmpty()).isFalse();
        stream.expect(1, 2, 3, 4, 5);
        assertThat(stream.isEmpty()).isFalse();
        stream.consume();
        assertThat(stream.isEmpty()).isTrue();
    }
}
