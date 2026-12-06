/*
 * Copyright (C) 2026 The Android Open Source Project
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

package android.car.builtin.remotecompose;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import android.content.Context;
import android.view.View;

import androidx.test.InstrumentationRegistry;

import com.android.internal.widget.remotecompose.core.RemoteComposeBuffer;
import com.android.internal.widget.remotecompose.core.operations.Header;
import com.android.internal.widget.remotecompose.player.RemoteDocument;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import java.util.List;

@RunWith(MockitoJUnitRunner.class)
public final class CarRemoteComposePlayerFactoryTest {

    private Context mContext;

    @Mock
    private CarRemoteComposeDocumentLifecycleListener mListener;

    @Before
    public void setUp() {
        mContext = InstrumentationRegistry.getTargetContext();
    }

    @Test
    public void createPlayer_returnsCarRemoteComposePlayerAsView() {
        View playerView = CarRemoteComposePlayerFactory.createPlayer(
                mContext, null, List.of(mListener));

        assertThat(playerView).isInstanceOf(CarRemoteComposePlayer.class);

        CarRemoteComposePlayer player = (CarRemoteComposePlayer) playerView;
        player.setDocument(createTestDocument());

        verify(mListener).onDocumentSet(eq(mContext), eq(player));
    }

    @Test
    public void createPlayer_withMultipleListeners_addsAllListeners() {
        CarRemoteComposeDocumentLifecycleListener listener1 =
                mock(CarRemoteComposeDocumentLifecycleListener.class);
        CarRemoteComposeDocumentLifecycleListener listener2 =
                mock(CarRemoteComposeDocumentLifecycleListener.class);

        View playerView = CarRemoteComposePlayerFactory.createPlayer(
                mContext, null, List.of(listener1, listener2));

        assertThat(playerView).isInstanceOf(CarRemoteComposePlayer.class);
        CarRemoteComposePlayer player = (CarRemoteComposePlayer) playerView;
        player.setDocument(createTestDocument());

        verify(listener1).onDocumentSet(eq(mContext), eq(player));
        verify(listener2).onDocumentSet(eq(mContext), eq(player));
    }

    @Test
    public void createPlayer_withEmptyListeners_createsSuccessfully() {
        View playerView = CarRemoteComposePlayerFactory.createPlayer(
                mContext, null, List.of());

        assertThat(playerView).isInstanceOf(CarRemoteComposePlayer.class);
    }

    private static RemoteDocument createTestDocument() {
        RemoteComposeBuffer buffer = new RemoteComposeBuffer();
        buffer.addHeader(new short[] {Header.DOC_WIDTH, Header.DOC_HEIGHT},
                new Object[] {100, 100});
        return new RemoteDocument(buffer.getBuffer().cloneBytes());
    }
}
