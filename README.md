# Protocol mapper group filter membership with regexp

*By please-open.it*

This mapper allows to map groups that only fits to a regexp (by name). 

It avoids mapping all user groups into a token.

## Installation

```bash
mvn clean install -Drevision=26.8.4 -Djava.version=21
```

Both variables are required:

- `revision`: the Keycloak version to build against, also used as the version of the generated JAR. It must match the version of your Keycloak server.
- `java.version`: the target Java version.

Keep the `clean` goal: when only `revision` changes, Maven does not recompile the sources, so an incompatibility with the new Keycloak version would only show up at runtime.

Copy the generated JAR from the `deployments/` directory to the `providers/` directory of Keycloak. Restart Keycloak.

## Usage

We recommend a dedicated scope for this mapper.

Add a mapper with "Add Mapper" then "by configuration"

![alt text](image.png)

The configuration is the same as the "groups" mapper in Keycloak, except on "regexp" field ; 

![alt text](image-1.png)


The expression follows the syntax of [`java.util.regex.Pattern`](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/util/regex/Pattern.html):

- It is searched anywhere in the name: `admin` keeps `admin` and `app-admin`. Use `^admin$` to keep only `admin`.
- When **Full group path** is on, it applies to the path: use `^/staff/`, not `^staff/`.

The expression is required. When it is missing or invalid, Keycloak refuses to save the mapper; the reason is in the server log. Since Keycloak 26.8.3, it also refuses to save the client that contains it, and to import a realm that contains it.

For a mapper that was saved or imported without this check, the claim is not added to the token, the login goes on, and an error is logged. Set its expression before changing its client or exporting its realm.

## Tests

```bash
mvn clean test -Drevision=26.8.4 -Djava.version=21
```

The tests also run during the build. They check the groups kept by an expression, with and without the full path, and the handling of a missing or invalid expression. They also check that the classes implement the API of the Keycloak version given by `revision`.
