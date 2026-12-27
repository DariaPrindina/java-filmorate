package ru.yandex.practicum.filmorate;

import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.jdbc.JdbcTest;
import org.springframework.context.annotation.Import;
import ru.yandex.practicum.filmorate.model.Film;
import ru.yandex.practicum.filmorate.model.Genre;
import ru.yandex.practicum.filmorate.model.Mpa;
import ru.yandex.practicum.filmorate.model.User;
import ru.yandex.practicum.filmorate.storage.film.FilmDbStorage;
import ru.yandex.practicum.filmorate.storage.genre.GenreDbStorage;
import ru.yandex.practicum.filmorate.storage.mpa.MpaDbStorage;
import ru.yandex.practicum.filmorate.storage.user.UserDbStorage;

import java.time.LocalDate;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@JdbcTest
@AutoConfigureTestDatabase
@Import({UserDbStorage.class, FilmDbStorage.class, GenreDbStorage.class, MpaDbStorage.class})
@RequiredArgsConstructor(onConstructor_ = @Autowired)
class DbStorageTest {
    private final UserDbStorage userStorage;
    private final FilmDbStorage filmStorage;
    private final GenreDbStorage genreStorage;
    private final MpaDbStorage mpaStorage;

    @Test
    void userCrud() {
        User user = userStorage.add(newUser("user"));

        assertThat(user.getId()).isPositive();
        assertThat(userStorage.findById(user.getId())).contains(user);
        assertThat(userStorage.findAll()).containsExactly(user);

        user.setEmail("new@example.com");
        user.setLogin("newLogin");
        user.setName("New name");
        user.setBirthday(LocalDate.of(1995, 1, 1));
        assertThat(userStorage.update(user)).isEqualTo(user);
        assertThat(userStorage.findById(user.getId())).contains(user);

        userStorage.delete(user.getId());
        assertThat(userStorage.findById(user.getId())).isEmpty();
        assertThat(userStorage.findAll()).isEmpty();
    }

    @Test
    void friendshipIsOneWay() {
        User first = userStorage.add(newUser("first"));
        User second = userStorage.add(newUser("second"));

        userStorage.addFriend(first.getId(), second.getId());
        userStorage.addFriend(first.getId(), second.getId());
        assertThat(userStorage.findById(first.getId()).orElseThrow().getFriends())
                .containsExactly(second.getId().longValue());
        assertThat(userStorage.findById(second.getId()).orElseThrow().getFriends()).isEmpty();

        first.setName("Updated");
        assertThat(userStorage.update(first).getFriends()).containsExactly(second.getId().longValue());

        userStorage.addFriend(second.getId(), first.getId());
        userStorage.removeFriend(first.getId(), second.getId());
        assertThat(userStorage.findById(first.getId()).orElseThrow().getFriends()).isEmpty();
        assertThat(userStorage.findById(second.getId()).orElseThrow().getFriends())
                .containsExactly(first.getId().longValue());

        userStorage.delete(first.getId());
        assertThat(userStorage.findById(second.getId()).orElseThrow().getFriends()).isEmpty();
    }

    @Test
    void filmCrud() {
        Film film = filmStorage.add(newFilm("Film"));

        assertThat(film.getId()).isPositive();
        assertThat(film.getMpa()).isEqualTo(new Mpa(1, "G"));
        assertThat(film.getGenres()).containsExactly(new Genre(1, "Комедия"), new Genre(2, "Драма"));
        assertThat(filmStorage.findById(film.getId())).contains(film);
        assertThat(filmStorage.findAll()).containsExactly(film);

        film.setName("Updated film");
        film.setDescription("Updated description");
        film.setReleaseDate(LocalDate.of(2001, 1, 1));
        film.setDuration(150);
        film.setMpa(new Mpa(4, null));
        film.setGenres(Set.of(new Genre(6, null)));
        Film updated = filmStorage.update(film);
        assertThat(updated.getName()).isEqualTo(film.getName());
        assertThat(updated.getDescription()).isEqualTo(film.getDescription());
        assertThat(updated.getReleaseDate()).isEqualTo(film.getReleaseDate());
        assertThat(updated.getDuration()).isEqualTo(film.getDuration());
        assertThat(updated.getMpa()).isEqualTo(new Mpa(4, "R"));
        assertThat(updated.getGenres()).containsExactly(new Genre(6, "Боевик"));

        updated.setGenres(Set.of());
        assertThat(filmStorage.update(updated).getGenres()).isEmpty();

        filmStorage.delete(film.getId());
        assertThat(filmStorage.findById(film.getId())).isEmpty();
        assertThat(filmStorage.findAll()).isEmpty();
    }

    @Test
    void likesAndPopularFilms() {
        User user = userStorage.add(newUser("user"));
        Film first = filmStorage.add(newFilm("First"));
        Film second = filmStorage.add(newFilm("Second"));

        filmStorage.addLike(second.getId(), user.getId());
        filmStorage.addLike(second.getId(), user.getId());
        assertThat(filmStorage.findById(second.getId()).orElseThrow().getLikes())
                .containsExactly(user.getId().longValue());
        assertThat(filmStorage.getPopular(1)).extracting(Film::getId).containsExactly(second.getId());
        assertThat(filmStorage.getPopular(2)).extracting(Film::getId)
                .containsExactly(second.getId(), first.getId());

        second.setName("Updated");
        assertThat(filmStorage.update(second).getLikes()).containsExactly(user.getId().longValue());

        filmStorage.removeLike(second.getId(), user.getId());
        assertThat(filmStorage.findById(second.getId()).orElseThrow().getLikes()).isEmpty();
        assertThat(filmStorage.getPopular(2)).extracting(Film::getId)
                .containsExactly(first.getId(), second.getId());

        filmStorage.addLike(second.getId(), user.getId());
        userStorage.delete(user.getId());
        assertThat(filmStorage.findById(second.getId()).orElseThrow().getLikes()).isEmpty();
    }

    @Test
    void genres() {
        assertThat(genreStorage.findAll()).extracting(Genre::getName)
                .containsExactly("Комедия", "Драма", "Мультфильм", "Триллер", "Документальный", "Боевик");
        assertThat(genreStorage.findById(1)).contains(new Genre(1, "Комедия"));
        assertThat(genreStorage.findById(7)).isEmpty();
    }

    @Test
    void ratings() {
        assertThat(mpaStorage.findAll()).extracting(Mpa::getName)
                .containsExactly("G", "PG", "PG-13", "R", "NC-17");
        assertThat(mpaStorage.findById(3)).contains(new Mpa(3, "PG-13"));
        assertThat(mpaStorage.findById(6)).isEmpty();
    }

    private User newUser(String login) {
        User user = new User();
        user.setLogin(login);
        user.setEmail(login + "@example.com");
        user.setName(login);
        user.setBirthday(LocalDate.of(1990, 1, 1));
        return user;
    }

    private Film newFilm(String name) {
        Film film = new Film();
        film.setName(name);
        film.setDescription("Description");
        film.setReleaseDate(LocalDate.of(2000, 1, 1));
        film.setDuration(120);
        film.setMpa(new Mpa(1, null));
        film.setGenres(Set.of(new Genre(2, null), new Genre(1, null), new Genre(1, "duplicate")));
        return film;
    }
}
