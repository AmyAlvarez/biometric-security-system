# compares a feature vector w stored profiles
from pathlib import Path
import numpy as np

# minimum similarity score required to consider a match
DEFAULT_THRESHOLD = 0.36  # same val as MATCH_THRESHOLD @ backend/app/config.py

def similarity(a, b):
    # compare two feature vectors using cosine simulaity 
    return float(np.dot(a, b) / (np.linalg.norm(a) * np.linalg.norm(b)))

def match(vector, profiles, threshold=DEFAULT_THRESHOLD):
    # profiles is user_id vector, returns user_id, score, or none, best_score
    best_id, best_score = None, 0.0
    for user_id, stored in profiles.items():
        score = similarity(vector, stored)
        if best_id is None or score > best_score:
            best_id, best_score = user_id, score

    # only return a match if it meets minimum threshold
    if best_score < threshold:
        return None, best_score
    return best_id, best_score

def save_profile(vector, path):
    path = Path(path)

    # create the parent folders if they don't exist
    path.parent.mkdir(parents=True, exist_ok=True)

    # save feature vector as a numpy file
    np.save(path, np.asarray(vector, dtype=np.float32))
    return str(path)

def load_profile(path):
    # load a previously saved feature vector
    return np.load(path)

