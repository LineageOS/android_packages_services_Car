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
package com.android.wm.shell.automotive.mumd.remote.internal;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.os.Parcel;
import android.os.Parcelable;
import android.view.SurfaceControl.Transaction;

@Hide
public record StartAnimationResultForProxy(
        boolean consumed,
        @NonNull Transaction startTransaction,
        @NonNull Transaction finishTransaction
) implements Parcelable {

    protected StartAnimationResultForProxy(Parcel in) {
        this(in.readByte() != 0,
                in.readParcelable(Transaction.class.getClassLoader(), Transaction.class),
                in.readParcelable(Transaction.class.getClassLoader(), Transaction.class));
    }

    public static final Creator<StartAnimationResultForProxy> CREATOR
            = new Creator<StartAnimationResultForProxy>() {
        @Override
        public StartAnimationResultForProxy createFromParcel(Parcel in) {
            return new StartAnimationResultForProxy(in);
        }

        @Override
        public StartAnimationResultForProxy[] newArray(int size) {
            return new StartAnimationResultForProxy[size];
        }
    };

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        dest.writeByte((byte) (consumed ? 1 : 0));
        dest.writeParcelable(startTransaction, 0);
        dest.writeParcelable(finishTransaction, 0);
    }
}
