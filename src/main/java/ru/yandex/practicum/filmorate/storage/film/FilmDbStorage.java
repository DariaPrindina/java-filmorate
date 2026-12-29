package ru.yandex.practicum.filmorate.storage.film;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import ru.yandex.practicum.filmorate.exception.NotFoundException;
import ru.yandex.practicum.filmorate.model.Film;
import ru.yandex.practicum.filmorate.model.Genre;
import ru.yandex.practicum.filmorate.model.Mpa;

import java.sql.PreparedStatement;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Repository
@RequiredArgsConstructor
public class FilmDbStorage implements FilmStorage {
    private static final String SELECT_FILMS = """
            SELECT f.*, m.name AS mpa_name
            FROM films f LEFT JOIN mpa m ON f.mpa_id = m.id
            """;

    private final JdbcTemplate jdbcTemplate;
    private final NamedParameterJdbcTemplate namedParameterJdbcTemplate;

    private final RowMapper<Film> filmMapper = (rs, rowNum) -> {
        Film film = new Film();
        film.setId(rs.getInt("id"));
        film.setName(rs.getString("name"));
        film.setDescription(rs.getString("description"));
        film.setReleaseDate(rs.getDate("release_date").toLocalDate());
        film.setDuration(rs.getInt("duration"));
        Integer mpaId = rs.getObject("mpa_id", Integer.class);
        if (mpaId != null) {
            film.setMpa(new Mpa(mpaId, rs.getString("mpa_name")));
        }
        return film;
    };

    @Override
    @Transactional
    public Film add(Film film) {
        Integer mpaId = getMpaId(film);
        String sql = "INSERT INTO films (name, description, release_date, duration, mpa_id) VALUES (?, ?, ?, ?, ?)";
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(sql, new String[]{"id"});
            statement.setString(1, film.getName());
            statement.setString(2, film.getDescription());
            statement.setObject(3, film.getReleaseDate());
            statement.setInt(4, film.getDuration());
            statement.setObject(5, mpaId);
            return statement;
        }, keyHolder);
        film.setId(keyHolder.getKey().intValue());
        saveGenres(film);
        return findById(film.getId()).orElseThrow();
    }

    @Override
    @Transactional
    public Film update(Film film) {
        Integer mpaId = getMpaId(film);
        String sql = """
                UPDATE films SET name = ?, description = ?, release_date = ?, duration = ?, mpa_id = ?
                WHERE id = ?
                """;
        int updated = jdbcTemplate.update(sql, film.getName(), film.getDescription(), film.getReleaseDate(),
                film.getDuration(), mpaId, film.getId());
        if (updated == 0) {
            throw new NotFoundException("Фильм с id=" + film.getId() + " не найден");
        }
        jdbcTemplate.update("DELETE FROM film_genres WHERE film_id = ?", film.getId());
        saveGenres(film);
        return findById(film.getId()).orElseThrow();
    }

    @Override
    public void delete(int id) {
        jdbcTemplate.update("DELETE FROM films WHERE id = ?", id);
    }

    @Override
    public Optional<Film> findById(int id) {
        List<Film> films = jdbcTemplate.query(SELECT_FILMS + " WHERE f.id = ?", filmMapper, id);
        return loadRelations(films).stream().findFirst();
    }

    @Override
    public List<Film> findAll() {
        List<Film> films = jdbcTemplate.query(SELECT_FILMS + " ORDER BY f.id", filmMapper);
        return loadRelations(films);
    }

    @Override
    public List<Film> getPopular(int count) {
        String sql = SELECT_FILMS + """
                ORDER BY (SELECT COUNT(*) FROM likes l WHERE l.film_id = f.id) DESC, f.id
                LIMIT ?
                """;
        List<Film> films = jdbcTemplate.query(sql, filmMapper, count);
        return loadRelations(films);
    }

    @Override
    public void addLike(int filmId, int userId) {
        jdbcTemplate.update("MERGE INTO likes (film_id, user_id) KEY (film_id, user_id) VALUES (?, ?)",
                filmId, userId);
    }

    @Override
    public void removeLike(int filmId, int userId) {
        jdbcTemplate.update("DELETE FROM likes WHERE film_id = ? AND user_id = ?", filmId, userId);
    }

    private Integer getMpaId(Film film) {
        return film.getMpa() == null ? null : film.getMpa().getId();
    }

    private void saveGenres(Film film) {
        if (film.getGenres() == null || film.getGenres().isEmpty()) {
            return;
        }
        List<Object[]> args = film.getGenres().stream()
                .map(Genre::getId)
                .distinct()
                .map(id -> new Object[]{film.getId(), id})
                .toList();
        jdbcTemplate.batchUpdate("INSERT INTO film_genres (film_id, genre_id) VALUES (?, ?)", args);
    }

    private List<Film> loadRelations(List<Film> films) {
        if (films.isEmpty()) {
            return films;
        }
        List<Integer> ids = films.stream().map(Film::getId).toList();
        Map<Integer, Set<Genre>> genres = loadGenres(ids);
        Map<Integer, Set<Long>> likes = loadLikes(ids);
        for (Film film : films) {
            film.getGenres().addAll(genres.getOrDefault(film.getId(), Set.of()));
            film.getLikes().addAll(likes.getOrDefault(film.getId(), Set.of()));
        }
        return films;
    }

    private Map<Integer, Set<Genre>> loadGenres(List<Integer> filmIds) {
        String sql = """
                SELECT fg.film_id, g.id, g.name FROM genres g
                JOIN film_genres fg ON g.id = fg.genre_id
                WHERE fg.film_id IN (:filmIds) ORDER BY fg.film_id, g.id
                """;
        Map<Integer, Set<Genre>> genres = new HashMap<>();
        namedParameterJdbcTemplate.query(sql, Map.of("filmIds", filmIds), rs -> {
            genres.computeIfAbsent(rs.getInt("film_id"), id -> new LinkedHashSet<>())
                    .add(new Genre(rs.getInt("id"), rs.getString("name")));
        });
        return genres;
    }

    private Map<Integer, Set<Long>> loadLikes(List<Integer> filmIds) {
        String sql = "SELECT film_id, user_id FROM likes WHERE film_id IN (:filmIds)";
        Map<Integer, Set<Long>> likes = new HashMap<>();
        namedParameterJdbcTemplate.query(sql, Map.of("filmIds", filmIds), rs -> {
            likes.computeIfAbsent(rs.getInt("film_id"), id -> new HashSet<>()).add(rs.getLong("user_id"));
        });
        return likes;
    }
}
