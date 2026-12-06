const http = require('http');
const fs = require('fs');
const path = require('path');
const url = require('url');

const PORT = process.env.PORT || 8080;
// Run from View Engine root directory
const ROOT_DIR = path.join(__dirname, '..');

const mimeTypes = {
    '.html': 'text/html',
    '.js': 'application/javascript',
    '.mjs': 'application/javascript',
    '.css': 'text/css',
    '.json': 'application/json',
    '.png': 'image/png',
    '.jpg': 'image/jpeg',
    '.svg': 'image/svg+xml',
    '.ico': 'image/x-icon',
    '.wasm': 'application/wasm',
    '.woff': 'font/woff',
    '.woff2': 'font/woff2',
    '.ttf': 'font/ttf',
    '.eot': 'application/vnd.ms-fontobject',
};

const server = http.createServer((req, res) => {
    // CORS for development
    res.setHeader('Access-Control-Allow-Origin', '*');
    res.setHeader('Access-Control-Allow-Methods', 'GET, POST, OPTIONS');
    res.setHeader('Access-Control-Allow-Headers', 'Content-Type');

    if (req.method === 'OPTIONS') {
        res.writeHead(204);
        res.end();
        return;
    }

    // Parse URL to remove query strings
    const parsedUrl = url.parse(req.url);
    let pathname = parsedUrl.pathname;

    // Security: prevent directory traversal
    if (pathname.includes('..')) {
        res.writeHead(403);
        res.end('Forbidden');
        return;
    }

    // Determine file path from View Engine root
    let filePath = path.join(ROOT_DIR, pathname === '/' ? 'frontend/index.html' : pathname);

    // Get extension for MIME type
    const ext = path.extname(filePath).toLowerCase();
    const contentType = mimeTypes[ext] || 'application/octet-stream';

    console.log(`[Server] Request: ${req.method} ${pathname} -> ${filePath}`);

    fs.readFile(filePath, (err, content) => {
        if (err) {
            console.log(`[Server] Error: ${err.code} for ${filePath}`);
            if (err.code === 'ENOENT') {
                // Try to find file without extension (for clean URLs)
                if (!ext) {
                    const htmlPath = filePath + '.html';
                    fs.readFile(htmlPath, (err2, content2) => {
                        if (!err2) {
                            res.writeHead(200, { 'Content-Type': 'text/html' });
                            res.end(content2);
                        } else {
                            // SPA fallback for client-side routing
                            fs.readFile(path.join(ROOT_DIR, 'frontend/index.html'), (err3, content3) => {
                                if (err3) {
                                    res.writeHead(404);
                                    res.end('Not Found');
                                } else {
                                    res.writeHead(200, { 'Content-Type': 'text/html' });
                                    res.end(content3);
                                }
                            });
                        }
                    });
                } else {
                    // For static assets (css, js, images), return 404
                    res.writeHead(404);
                    res.end('Not Found');
                }
            } else {
                res.writeHead(500);
                res.end('Server Error');
            }
        } else {
            console.log(`[Server] Served: ${pathname} (${contentType})`);
            res.writeHead(200, { 'Content-Type': contentType });
            res.end(content);
        }
    });
});

server.listen(PORT, () => {
    console.log(`Frontend server running on http://localhost:${PORT}`);
    console.log(`Serving from: ${ROOT_DIR}`);
});