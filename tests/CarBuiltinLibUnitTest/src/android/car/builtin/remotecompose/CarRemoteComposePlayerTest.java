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

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import android.content.Context;

import androidx.test.InstrumentationRegistry;

import com.android.internal.widget.remotecompose.core.RemoteComposeBuffer;
import com.android.internal.widget.remotecompose.core.operations.Header;
import com.android.internal.widget.remotecompose.player.RemoteDocument;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

@RunWith(MockitoJUnitRunner.class)
public final class CarRemoteComposePlayerTest {

    private Context mContext;
    private CarRemoteComposePlayer mPlayer;

    @Mock
    private CarRemoteComposeDocumentLifecycleListener mListener;

    @Before
    public void setUp() {
        mContext = InstrumentationRegistry.getTargetContext();
        mPlayer = new CarRemoteComposePlayer(mContext);
    }

    @Test
    public void addDocumentLifecycleListener_onDocumentSet_triggersListener() {
        mPlayer.addDocumentLifecycleListener(mListener);

        mPlayer.setDocument(createTestDocument());

        verify(mListener).onDocumentSet(eq(mContext), eq(mPlayer));
    }

    @Test
    public void setDocument_sameDocumentInstance_doesNotTriggerListenerTwice() {
        mPlayer.addDocumentLifecycleListener(mListener);
        RemoteDocument doc = createTestDocument();

        mPlayer.setDocument(doc);
        verify(mListener, times(1)).onDocumentSet(eq(mContext), eq(mPlayer));

        mPlayer.setDocument(doc);
        verify(mListener, times(1)).onDocumentSet(eq(mContext), eq(mPlayer));
    }

    @Test
    public void setDocument_differentDocumentInstance_triggersListenerTwice() {
        mPlayer.addDocumentLifecycleListener(mListener);
        RemoteDocument doc1 = createTestDocument();
        RemoteDocument doc2 = createTestDocument();

        mPlayer.setDocument(doc1);
        verify(mListener, times(1)).onDocumentSet(eq(mContext), eq(mPlayer));

        mPlayer.setDocument(doc2);
        verify(mListener, times(2)).onDocumentSet(eq(mContext), eq(mPlayer));
    }

    private static RemoteDocument createTestDocument() {
        RemoteComposeBuffer buffer = new RemoteComposeBuffer();
        buffer.addHeader(new short[] {Header.DOC_WIDTH, Header.DOC_HEIGHT},
                new Object[] {100, 100});
        return new RemoteDocument(buffer.getBuffer().cloneBytes());
    }
}
