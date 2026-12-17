import { describe, expect, it, vi } from 'vitest';

vi.mock('firebase/app', () => ({
  initializeApp: vi.fn(() => ({})),
}));

vi.mock('firebase/auth', () => ({
  FacebookAuthProvider: class {
    addScope() {}
  },
  GoogleAuthProvider: class {
    setCustomParameters() {}
    static credentialFromResult() {
      return null;
    }
  },
  createUserWithEmailAndPassword: vi.fn(),
  getAuth: vi.fn(() => ({ currentUser: null })),
  getRedirectResult: vi.fn(),
  onAuthStateChanged: vi.fn(),
  sendPasswordResetEmail: vi.fn(),
  signInAnonymously: vi.fn(),
  signInWithEmailAndPassword: vi.fn(),
  signInWithPopup: vi.fn(),
  signInWithRedirect: vi.fn(),
  signOut: vi.fn(),
  updateProfile: vi.fn(),
}));

vi.mock('firebase/firestore', () => ({
  doc: vi.fn(),
  getDocFromServer: vi.fn(),
  getFirestore: vi.fn(() => ({})),
  initializeFirestore: vi.fn(() => ({})),
  persistentLocalCache: vi.fn(() => ({})),
  persistentMultipleTabManager: vi.fn(() => ({})),
}));

import { isFirestoreOfflineOrTransientError } from '../firebase';

describe('firebase.isFirestoreOfflineOrTransientError', () => {
  it('detects offline, unavailable, and auth network errors', () => {
    expect(
      isFirestoreOfflineOrTransientError(
        new Error('Failed to get document because the client is offline.')
      )
    ).toBe(true);

    expect(
      isFirestoreOfflineOrTransientError({
        code: 'unavailable',
        message: 'Could not reach Cloud Firestore backend.',
      })
    ).toBe(true);

    expect(
      isFirestoreOfflineOrTransientError({
        code: 'auth/network-request-failed',
        message: 'Firebase: Error (auth/network-request-failed).',
      })
    ).toBe(true);
  });

  it('never classifies permission-denied errors as transient offline errors', () => {
    expect(
      isFirestoreOfflineOrTransientError({
        code: 'permission-denied',
        message: 'Missing or insufficient permissions.',
      })
    ).toBe(false);

    expect(
      isFirestoreOfflineOrTransientError(
        new Error('Missing or insufficient permissions.')
      )
    ).toBe(false);

    expect(isFirestoreOfflineOrTransientError(new Error('Validation failed'))).toBe(
      false
    );
  });
});
