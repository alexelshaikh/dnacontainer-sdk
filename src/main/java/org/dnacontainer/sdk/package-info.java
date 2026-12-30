/**
 * Java 17 contracts for algorithms that store digital data in fixed-width strings of A, C, G and T.
 * A community submission supplies one public class in a named package with a public no-argument
 * constructor. Implement one of the four plugin interfaces with {@code Map<String, String>} for
 * settings and {@code String} for the sequence type.
 *
 * <h2 id="descriptor">Describe the algorithm</h2>
 * Return the same immutable {@link org.dnacontainer.sdk.Descriptor} on every call. For example,
 * a constraint with a configurable length limit can declare its metadata as follows.
 * <pre>{@code
 * var limit = new Parameter("limit", "Maximum length", "integer", "192", 1L, 16384L);
 * var descriptor = new Descriptor("org.example.length", "Length limit",
 *         Category.CONSTRAINT, 1, "1.0.0", Set.of("classic", "native"),
 *         Set.of("strand"), List.of(limit), false);
 * var defaults = descriptor.resolve(Map.of());
 * var settings = descriptor.resolve(Map.of("limit", "96"));
 * }</pre>
 * <ul>
 *   <li>Keep {@code id} stable across releases. Use 3 to 64 lowercase ASCII letters, digits,
 *       dots or hyphens, beginning with a letter. Avoid consecutive dots and a trailing dot.</li>
 *   <li>Give the implementation a readable {@code label} and a three-part
 *       {@code implementationVersion}. Each part has one to nine decimal digits with no leading
 *       zeros except for zero itself. Check community identifiers with
 *       {@link org.dnacontainer.sdk.Descriptor#validId} and releases with
 *       {@link org.dnacontainer.sdk.Descriptor#validVersion}. The constructor also accepts
 *       historical identifiers.</li>
 *   <li>Start {@code formatVersion} at 1. Increase it when stored data needs a different decoder.
 *       Keep the earlier decoder and its settings available for previously written data.
 *       Set {@code legacy} to {@code false} for new submissions.</li>
 *   <li>Choose the matching {@code category} and declare only supported {@code backends}
 *       ({@code classic}, {@code native}) and {@code targets}. The constructor copies both
 *       nonempty sets and the ordered list of {@code parameters}.</li>
 * </ul>
 *
 * <table>
 *   <caption>Targets for community plugins</caption>
 *   <thead><tr><th>Category</th><th>Interface</th><th>Targets</th></tr></thead>
 *   <tbody>
 *     <tr><td>FILE_ENCODER</td><td>{@link org.dnacontainer.sdk.FileEncoderPlugin}</td>
 *         <td>{@code file} and optionally {@code text}. Ordered workspace encoders require both.</td></tr>
 *     <tr><td>ERROR_CORRECTION</td><td>{@link org.dnacontainer.sdk.ErrorCorrectionPlugin}</td>
 *         <td>{@code payload} and optionally {@code address} for Classic</td></tr>
 *     <tr><td>OPTIMISATION</td><td>{@link org.dnacontainer.sdk.DnaOptimisationPlugin}</td>
 *         <td>{@code payload} and optionally {@code address} for Classic</td></tr>
 *     <tr><td>CONSTRAINT</td><td>{@link org.dnacontainer.sdk.DnaConstraintPlugin}</td>
 *         <td>{@code strand}</td></tr>
 *   </tbody>
 * </table>
 *
 * <h2 id="parameters">Resolve settings</h2>
 * Give each {@link org.dnacontainer.sdk.Parameter} a unique {@code name} of up to 96 characters.
 * Start with an ASCII letter, then use ASCII letters, digits, dots, underscores or hyphens.
 * Supply a nonblank {@code label} and a textual {@code defaultValue} that passes the same checks
 * as an explicit value. Values are limited to 1024 characters.
 * <ul>
 *   <li>{@code integer} uses the canonical decimal form of a signed Java {@code long}.
 *       The inclusive {@code minimum} and {@code maximum} can each be {@code null}.</li>
 *   <li>{@code boolean} accepts exactly {@code true} or {@code false}.</li>
 *   <li>{@code string} accepts text, including an empty string. An optional list of up to
 *       16 distinct choices restricts accepted values and must include the default.</li>
 * </ul>
 * Use {@code null} for both bounds on non-integer parameters. The nine-argument constructor
 * takes a description (up to 400 characters), unit (up to 32 characters) and choices after the bounds.
 * Pass empty strings and an empty list to omit them. Keep all fields free of control characters.
 * Up to 16 parameters may use 8192 UTF-8 bytes in the canonical JSON schema. The same byte limit
 * applies separately to the resolved names and values together.
 * {@link org.dnacontainer.sdk.Descriptor#resolve} fills absent settings, checks each value
 * and rejects unknown names with {@link IllegalArgumentException}. Check relationships between
 * settings in the plugin. Keep the resolved map with the encoded data so changed defaults
 * cannot affect decoding.
 *
 * <h2>Independent calls</h2>
 * Keep working state local to each call. Callers may share a codec across threads and open
 * another instance to decode. Check {@link org.dnacontainer.sdk.AlgorithmPlugin#checkCancelled()}
 * at the start of data processing and in long loops. Let cancellation propagate with the
 * interrupt status intact.
 */
package org.dnacontainer.sdk;
