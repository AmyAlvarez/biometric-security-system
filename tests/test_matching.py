import numpy as np
import pytest

from computer_vision.matching import (
    DEFAULT_THRESHOLD,
    load_profile,
    match,
    save_profile,
    similarity,
)

def random_face(seed):
    # fake 128-value face vector (length 1)
    v = np.random.default_rng(seed).normal(size=128).astype(np.float32)
    return v / np.linalg.norm(v)

def nudged(vector, amount, seed=99):
    # same face with a bit of noise, like a second photo. Higher amount = less similar
    noise = np.random.default_rng(seed).normal(size=vector.shape).astype(np.float32)
    v = vector + amount * noise / np.linalg.norm(noise)
    return v / np.linalg.norm(v)



def test_identical_vectors_have_similarity_one():
    face = random_face(1)
    assert similarity(face, face) == pytest.approx(1.0)


def test_opposite_vectors_have_similarity_minus_one():
    face = random_face(1)
    assert similarity(face, -face) == pytest.approx(-1.0)


def test_similarity_ignores_vector_length():
    # only direction needed
    face = random_face(1)
    assert similarity(face * 5, face) == pytest.approx(1.0)


def test_different_people_are_not_similar():
    # unrelated vectors land near 0, well under the threshold
    assert similarity(random_face(1), random_face(2)) < DEFAULT_THRESHOLD


@pytest.fixture
def enrolled():
    # three enrolled people, {name: vector}, like main.py loads from data/faces/
    return {"Amy": random_face(1), "Ryan": random_face(2), "Alexis": random_face(3)}


def test_match_finds_the_right_person(enrolled):
    camera_vector = nudged(enrolled["Amy"], amount=0.3)  # new photo of Amy

    name, score = match(camera_vector, enrolled)

    assert name == "Amy"
    assert score >= DEFAULT_THRESHOLD


def test_match_picks_the_closest_person_not_the_first(enrolled):
    # Alexis is last in the dict but should still win
    name, _ = match(nudged(enrolled["Alexis"], amount=0.2), enrolled)
    assert name == "Alexis"


def test_stranger_is_not_matched(enrolled):
    # unknown face no name, but we still get the best score (shown as Match %).
    name, score = match(random_face(42), enrolled)

    assert name is None
    assert score < DEFAULT_THRESHOLD


def test_threshold_is_the_cutoff(enrolled):
    camera_vector = nudged(enrolled["Amy"], amount=0.3)
    _, score = match(camera_vector, enrolled)

    assert match(camera_vector, enrolled, threshold=score - 0.01)[0] == "Amy"
    assert match(camera_vector, enrolled, threshold=score + 0.01)[0] is None


def test_nobody_enrolled_matches_nobody():
    # empty faces folder
    name, score = match(random_face(1), {})
    assert name is None
    assert score == 0.0


# save_profile() / load_profile()

def test_profile_survives_save_and_load(tmp_path):
    # tmp_path is a temporary folder pytest cleans up
    face = random_face(1)
    path = tmp_path / "faces" / "Amy.npy"  # "faces" doesn't exist yet

    save_profile(face, path)
    loaded = load_profile(path)

    assert path.exists()
    assert loaded.dtype == np.float32
    np.testing.assert_allclose(loaded, face)
