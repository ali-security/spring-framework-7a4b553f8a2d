/*
 * Copyright 2002-2019 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.springframework.web.reactive.resource;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.GZIPOutputStream;

import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ExtensionContext.Namespace;
import org.junit.jupiter.api.extension.ExtensionContext.Store;
import org.junit.jupiter.api.extension.ParameterContext;
import org.junit.jupiter.api.extension.ParameterResolver;

import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.lang.Nullable;
import org.springframework.util.FileCopyUtils;

/**
 * @author Andy Wilkinson
 * @since 5.2.2
 */
class GzipSupport implements AfterEachCallback, ParameterResolver {

	private static final Namespace namespace = Namespace.create(GzipSupport.class);

	@Override
	public void afterEach(ExtensionContext context) throws Exception {
		GzippedFiles gzippedFiles = getStore(context).remove(GzippedFiles.class, GzippedFiles.class);
		if (gzippedFiles != null) {
			try {
				for (File gzippedFile: gzippedFiles.created) {
					gzippedFile.delete();
				}
			}
			finally {
				gzippedFiles.unlock();
			}
		}
	}

	@Override
	public boolean supportsParameter(ParameterContext parameterContext, ExtensionContext extensionContext) {
		return parameterContext.getParameter().getType().equals(GzippedFiles.class);
	}

	@Override
	public Object resolveParameter(ParameterContext parameterContext, ExtensionContext extensionContext) {
		return getStore(extensionContext).getOrComputeIfAbsent(GzippedFiles.class);
	}

	private Store getStore(ExtensionContext extensionContext) {
		return extensionContext.getStore(namespace);
	}

	static class GzippedFiles {

		private final Set<File> created = new HashSet<>();

		@Nullable
		private FileChannel lockChannel;

		void create(String filePath) {
			try {
				Resource location = new ClassPathResource("test/", EncodedResourceResolverTests.class);
				lock(location);
				Resource resource = new FileSystemResource(location.createRelative(filePath).getFile());

				Path gzFilePath = Paths.get(resource.getFile().getAbsolutePath() + ".gz");
				Files.deleteIfExists(gzFilePath);

				File gzFile = Files.createFile(gzFilePath).toFile();
				GZIPOutputStream out = new GZIPOutputStream(new FileOutputStream(gzFile));
				FileCopyUtils.copy(resource.getInputStream(), out);
				created.add(gzFile);
			}
			catch (IOException ex) {
				throw new RuntimeException(ex);
			}
		}

		/**
		 * Test classes in this module run in parallel forks and share the same
		 * gzipped files, so hold an inter-process lock from the first file created
		 * by a test until those files are deleted after it.
		 */
		private void lock(Resource location) throws IOException {
			if (this.lockChannel == null) {
				File lockFile = new File(location.getFile().getParentFile(), "gzip-support.lock");
				FileChannel channel = FileChannel.open(lockFile.toPath(),
						StandardOpenOption.CREATE, StandardOpenOption.WRITE);
				try {
					channel.lock();
				}
				catch (IOException | RuntimeException ex) {
					channel.close();
					throw ex;
				}
				this.lockChannel = channel;
			}
		}

		void unlock() throws IOException {
			if (this.lockChannel != null) {
				// Closing the channel releases the lock
				this.lockChannel.close();
				this.lockChannel = null;
			}
		}

	}

}
